package com.essage.core.telephony

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import android.telephony.PhoneStateListener
import android.telephony.ServiceState
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Watches outgoing messages until the radio answers (see [OutboxRules] for the rules):
 * fails those that never hear back, holds those the radio refused for lack of service and sends
 * them again once there is service, and cancels on request.
 *
 * It looks again at the next deadline twice over: with a timer while the process runs, and with
 * an alarm for when the process was frozen or killed in the meantime. A look at startup catches
 * whatever happened while neither ran.
 */
internal class Outbox(
    private val context: Context,
    private val tracker: () -> PartTracker,
) : SendingControl {

    /** Hands a waiting SMS to the radio again; throws when it can't. Set once by the wiring. */
    @Volatile var resend: ((messageId: Long, address: String, body: String, subscriptionId: Int) -> Unit)? = null

    /** See [Telephony.sendResultListener]. */
    @Volatile var sendResultListener: SendResultListener? = null

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> Log.w(TAG, "Outbox check failed", e) },
    )
    private val lock = Mutex()
    @Volatile private var timer: Job? = null
    @Volatile private var hasWaiting = false
    private val service = ServiceWatch()

    /** Something was handed off, answered, queued or cancelled: look again. */
    fun changed() {
        scope.launch { check() }
    }

    /** The phone probably has service again (it found service, or a text just came in). */
    fun serviceBack() {
        if (hasWaiting) scope.launch { check(serviceBack = true) }
    }

    suspend fun check(serviceBack: Boolean = false) = lock.withLock {
        val now = System.currentTimeMillis()
        val plan = OutboxRules.plan(readSms(), readMms(), now, serviceBack)

        plan.timedOutSms.forEach { id ->
            // Not if the radio said "no service" in the meantime: that one waits instead.
            if (updateSms(id, failed(OutboxRules.SWEEP_ERROR_CODE), "${SmsColumns.TYPE} IN (${SmsType.OUTBOX}, ${SmsType.QUEUED}) AND NOT ($WAITING_SELECTION)")) {
                Log.i(TAG, "SMS $id had no answer from the radio in time; marked failed")
                reportNotSent(id, isMms = false)
            }
        }
        plan.gaveUpSms.forEach { id ->
            if (updateSms(id, failed(0), WAITING_SELECTION)) {
                Log.i(TAG, "SMS $id waited too long for service; marked failed")
                reportNotSent(id, isMms = false)
            }
        }
        plan.timedOutMms.forEach { id ->
            val values = ContentValues().apply { put(MmsColumns.MESSAGE_BOX, MmsBox.FAILED) }
            if (update(ContentUris.withAppendedId(Mms.CONTENT_URI, id), values, "${MmsColumns.MESSAGE_BOX} = ${MmsBox.OUTBOX}")) {
                Log.i(TAG, "MMS $id had no answer in time; marked failed")
                reportNotSent(id, isMms = true)
            }
        }
        plan.retrySms.forEach { id -> sendAgain(id, now) }

        val after = readSms()
        // Part counts of messages no longer on their way: their results will never come.
        tracker().retainOnly(after.filter { it.type == SmsType.OUTBOX }.map { it.id }.toSet())

        schedule(plan.nextCheckMillis)
        val waitingSims = after.filter { it.isWaiting }.map { it.subscriptionId }.toSet()
        hasWaiting = waitingSims.isNotEmpty()
        withContext(Dispatchers.Main) { service.watch(waitingSims) }
    }

    override suspend fun cancel(messageId: Long, isMms: Boolean): Boolean = withContext(Dispatchers.IO) {
        val done = lock.withLock {
            if (isMms) {
                // Can't be called back from the radio; a late "sent" still corrects it.
                val values = ContentValues().apply { put(MmsColumns.MESSAGE_BOX, MmsBox.FAILED) }
                update(ContentUris.withAppendedId(Mms.CONTENT_URI, messageId), values, "${MmsColumns.MESSAGE_BOX} = ${MmsBox.OUTBOX}")
            } else {
                // Never with the radio (waiting for service): really cancelled.
                updateSms(messageId, failed(0), "${SmsColumns.TYPE} = ${SmsType.QUEUED}") ||
                    // With the radio, which can't be asked to stop: shown as not sent, and a late
                    // "sent" corrects it rather than hide a text the other side did get.
                    updateSms(messageId, failed(OutboxRules.SWEEP_ERROR_CODE), "${SmsColumns.TYPE} = ${SmsType.OUTBOX}")
            }
        }
        if (done) changed()
        done
    }

    /** The radio said no part went out for lack of service: hold the message and try again later. */
    fun markWaiting(messageId: Long) {
        val values = ContentValues().apply {
            put(SmsColumns.TYPE, SmsType.QUEUED)
            put(OutboxRules.ERROR_CODE_COLUMN, OutboxRules.WAITING_ERROR_CODE)
        }
        // Only from the outbox: a message the user cancelled or that timed out meanwhile stays failed.
        if (updateSms(messageId, values, "${SmsColumns.TYPE} = ${SmsType.OUTBOX}")) {
            Log.i(TAG, "SMS $messageId found no service; waiting to send it again")
        }
        changed()
    }

    /** Tells [sendResultListener] that [id] failed (not when the user cancelled it: they know). */
    fun reportNotSent(id: Long, isMms: Boolean) = report(id, isMms) { listener, message -> listener.onNotSent(message) }

    /** Tells [sendResultListener] that [id] went out. */
    fun reportSent(id: Long, isMms: Boolean) = report(id, isMms) { listener, message -> listener.onSent(message) }

    private fun report(id: Long, isMms: Boolean, tell: suspend (SendResultListener, SentMessage) -> Unit) {
        val listener = sendResultListener ?: return
        scope.launch {
            val uri = ContentUris.withAppendedId(if (isMms) Mms.CONTENT_URI else Sms.CONTENT_URI, id)
            val message = context.contentResolver.queryList(
                uri,
                if (isMms) {
                    arrayOf(MmsColumns.THREAD_ID, MmsColumns.DATE)
                } else {
                    arrayOf(SmsColumns.THREAD_ID, SmsColumns.BODY, SmsColumns.DATE)
                },
            ) { c ->
                SentMessage(
                    messageId = id,
                    threadId = c.long(if (isMms) MmsColumns.THREAD_ID else SmsColumns.THREAD_ID),
                    body = if (isMms) "" else c.string(SmsColumns.BODY).orEmpty(),
                    // MMS dates are in seconds.
                    dateMillis = if (isMms) c.long(MmsColumns.DATE) * 1000L else c.long(SmsColumns.DATE),
                    isMms = isMms,
                )
            }.firstOrNull() ?: return@launch
            tell(listener, message)
        }
    }

    private fun sendAgain(id: Long, now: Long) {
        val row = context.contentResolver.queryList(
            ContentUris.withAppendedId(Sms.CONTENT_URI, id),
            arrayOf(SmsColumns.ADDRESS, SmsColumns.BODY, SmsColumns.SUBSCRIPTION_ID),
        ) { c -> Triple(c.string(SmsColumns.ADDRESS), c.string(SmsColumns.BODY), c.int(SmsColumns.SUBSCRIPTION_ID, -1)) }
            .firstOrNull() ?: return
        val (address, body, sim) = row
        val hand = resend ?: return
        // Claim it first, so a Cancel at the same moment can't be overtaken.
        val claim = ContentValues().apply {
            put(SmsColumns.TYPE, SmsType.OUTBOX)
            put(SmsColumns.DATE_SENT, now)
            put(OutboxRules.ERROR_CODE_COLUMN, 0)
        }
        if (address.isNullOrBlank() || body.isNullOrEmpty() || !updateSms(id, claim, WAITING_SELECTION)) return
        tracker().forget(id)
        try {
            hand(id, address, body, sim)
            Log.i(TAG, "Trying waiting SMS $id again")
        } catch (e: RuntimeException) {
            Log.e(TAG, "Sending waiting SMS $id failed", e)
            updateSms(id, failed(0), "${SmsColumns.TYPE} = ${SmsType.OUTBOX}")
        }
    }

    private fun readSms(): List<OutgoingSms> = context.contentResolver.queryList(
        Sms.CONTENT_URI,
        arrayOf(SmsColumns.ID, SmsColumns.TYPE, SmsColumns.DATE, SmsColumns.DATE_SENT, OutboxRules.ERROR_CODE_COLUMN, SmsColumns.SUBSCRIPTION_ID),
        "${SmsColumns.TYPE} IN (${SmsType.OUTBOX}, ${SmsType.QUEUED})",
    ) { c ->
        OutgoingSms(
            id = c.long(SmsColumns.ID),
            type = c.int(SmsColumns.TYPE),
            dateMillis = c.long(SmsColumns.DATE),
            handedOffMillis = c.long(SmsColumns.DATE_SENT),
            errorCode = c.int(OutboxRules.ERROR_CODE_COLUMN),
            subscriptionId = c.int(SmsColumns.SUBSCRIPTION_ID, -1),
        )
    }

    private fun readMms(): List<OutgoingMms> = context.contentResolver.queryList(
        Mms.CONTENT_URI,
        arrayOf(MmsColumns.ID, MmsColumns.DATE),
        "${MmsColumns.MESSAGE_BOX} = ${MmsBox.OUTBOX}",
    ) { c -> OutgoingMms(c.long(MmsColumns.ID), c.long(MmsColumns.DATE) * 1000L) }

    private fun failed(errorCode: Int) = ContentValues().apply {
        put(SmsColumns.TYPE, SmsType.FAILED)
        put(OutboxRules.ERROR_CODE_COLUMN, errorCode)
    }

    private fun updateSms(id: Long, values: ContentValues, selection: String): Boolean =
        update(ContentUris.withAppendedId(Sms.CONTENT_URI, id), values, selection)

    private fun update(uri: android.net.Uri, values: ContentValues, selection: String): Boolean = try {
        context.contentResolver.update(uri, values, selection, null) > 0
    } catch (e: RuntimeException) {
        // No longer the default SMS app, or an OEM provider that refuses: leave the row alone.
        Log.w(TAG, "Outbox update of $uri failed", e)
        false
    }

    private fun schedule(at: Long?) {
        timer?.cancel()
        timer = null
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, OutboxAlarmReceiver::class.java).setAction(OutboxAlarmReceiver.ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            alarms?.cancel(pending)
            return
        }
        timer = scope.launch {
            delay((at - System.currentTimeMillis()).coerceAtLeast(0L) + TIMER_SLACK_MILLIS)
            // Not a child of this job: the check re-schedules, which cancels this timer.
            scope.launch { check() }
        }
        try {
            // No wakeup: the timer covers a running process, and a sleeping phone can wait for
            // the screen to come on.
            alarms?.set(AlarmManager.RTC, at + TIMER_SLACK_MILLIS, pending)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not arm the outbox alarm", e)
        }
    }

    /** Listens for service on the SIMs that have messages waiting, and only while they do. */
    private inner class ServiceWatch {
        private val registered = HashMap<Int, () -> Unit>()

        /** Main thread. */
        fun watch(sims: Set<Int>) {
            registered.keys.filterNot { it in sims }.forEach { registered.remove(it)?.invoke() }
            sims.filterNot { it in registered }.forEach { sim ->
                val stop = try {
                    listen(sim)
                } catch (e: RuntimeException) {
                    // Not allowed or not there: the regular retries still cover it.
                    Log.w(TAG, "Could not listen for service on SIM $sim", e)
                    null
                }
                if (stop != null) registered[sim] = stop
            }
        }

        private fun listen(sim: Int): (() -> Unit)? {
            val base = context.getSystemService(TelephonyManager::class.java) ?: return null
            val manager = if (sim >= 0) base.createForSubscriptionId(sim) else base
            val onState: (ServiceState) -> Unit = { state ->
                if (state.state == ServiceState.STATE_IN_SERVICE) serviceBack()
            }
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listenS(manager, onState) else listenLegacy(manager, onState)
        }

        @Suppress("DEPRECATION")
        private fun listenLegacy(manager: TelephonyManager, onState: (ServiceState) -> Unit): () -> Unit {
            val listener = object : PhoneStateListener(context.mainExecutor) {
                @Deprecated("Deprecated in Java")
                override fun onServiceStateChanged(serviceState: ServiceState?) {
                    serviceState?.let(onState)
                }
            }
            manager.listen(listener, PhoneStateListener.LISTEN_SERVICE_STATE)
            return { manager.listen(listener, PhoneStateListener.LISTEN_NONE) }
        }

        @RequiresApi(Build.VERSION_CODES.S)
        private fun listenS(manager: TelephonyManager, onState: (ServiceState) -> Unit): () -> Unit {
            val callback = object : TelephonyCallback(), TelephonyCallback.ServiceStateListener {
                override fun onServiceStateChanged(serviceState: ServiceState) = onState(serviceState)
            }
            manager.registerTelephonyCallback(context.mainExecutor, callback)
            return { manager.unregisterTelephonyCallback(callback) }
        }
    }

    private companion object {
        /** Lands just past a deadline, so the check finds it due rather than a moment early. */
        const val TIMER_SLACK_MILLIS = 1_000L

        val WAITING_SELECTION =
            "${SmsColumns.TYPE} = ${SmsType.QUEUED} AND ${OutboxRules.ERROR_CODE_COLUMN} = ${OutboxRules.WAITING_ERROR_CODE}"
    }
}

/** Fires at the outbox's next deadline, in case the process was frozen or gone when it came. */
// Public: the manifest instantiates it by name.
class OutboxAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val pending = goAsync()
        val outbox = Telephony.create(context).outbox
        CoroutineScope(Dispatchers.IO).launch {
            try {
                outbox.check()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Outbox alarm check failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    internal companion object {
        const val ACTION = "com.essage.core.telephony.OUTBOX_CHECK"
    }
}
