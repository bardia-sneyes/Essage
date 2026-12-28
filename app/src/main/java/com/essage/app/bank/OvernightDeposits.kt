package com.essage.app.bank

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.essage.app.EssageApp
import com.essage.app.essageApp
import com.essage.app.otp.OtpOverlay
import com.essage.app.otp.PopupLog
import com.essage.app.receiver.IncomingBoost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId

/**
 * Deposits that arrive at night on a locked phone make no sound; the first unlock shows them
 * together in one card. Their silent notifications wait in the shade as usual. Payments made on a
 * locked phone, at any hour, wait here too when Money wants to know what they were for.
 *
 * Only the messages' ids are kept. A text read or deleted before the unlock is left out, and
 * nothing older than a day is shown.
 *
 * Android tells only running apps about an unlock, so there are two ways to it: a receiver while
 * Essage happens to run, and an alarm that never wakes the phone but is due when it wakes by itself.
 */
object OvernightDeposits {
    private const val TAG = "OvernightDeposits"
    private const val PREFS = "overnight_deposits"
    private const val KEY_IDS = "ids"
    private const val KEY_PAYMENTS = "payments"
    private const val KEY_SINCE = "since"

    /** Midnight until this hour is night. */
    private const val MORNING_HOUR = 7
    private const val MAX_AGE_MILLIS = 24 * 60 * 60_000L
    private const val RECHECK_MILLIS = 5 * 60_000L

    /** The screen is on but still locked: the unlock is probably seconds away. */
    private const val UNLOCK_WAIT_MILLIS = 8_000L
    private const val RECHECK_SOON_MILLIS = 60_000L

    /** A little longer than the card stays, and within a receiver's time. */
    private const val SHOWN_WAIT_MILLIS = 8_000L
    private const val MAX_READ = 500

    private val lock = Any()
    private val showing = Mutex()
    private var unlocks: BroadcastReceiver? = null

    fun isNight(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean =
        Instant.ofEpochMilli(millis).atZone(zone).hour < MORNING_HOUR

    /** Keeps [messageId] for the card at the next unlock. */
    fun add(app: EssageApp, messageId: Long, now: Long = System.currentTimeMillis()) {
        keep(app, KEY_IDS, messageId, now)
        PopupLog.add(app, "Night deposit kept for the next unlock")
    }

    /** Keeps the payment in the text [messageId], to ask at the next unlock what it was for. */
    fun addPayment(app: EssageApp, messageId: Long, now: Long = System.currentTimeMillis()) {
        keep(app, KEY_PAYMENTS, messageId, now)
        PopupLog.add(app, "Payment kept for the next unlock")
    }

    private fun keep(app: EssageApp, key: String, messageId: Long, now: Long) {
        synchronized(lock) {
            val prefs = prefs(app)
            val first = !hasPending(app)
            prefs.edit {
                putStringSet(key, prefs.getStringSet(key, null).orEmpty() + messageId.toString())
                if (first) putLong(KEY_SINCE, now)
            }
        }
        watch(app)
    }

    /** When the process starts: carries on waiting for the unlock if something is kept. */
    fun resume(app: EssageApp) {
        if (hasPending(app)) watch(app)
    }

    internal fun hasPending(context: Context): Boolean =
        listOf(KEY_IDS, KEY_PAYMENTS).any { !prefs(context).getStringSet(it, null).isNullOrEmpty() }

    private fun ids(context: Context, key: String): Set<Long> =
        prefs(context).getStringSet(key, null).orEmpty().mapNotNullTo(HashSet()) { it.toLongOrNull() }

    /** Shows what is kept if the phone is unlocked; true when nothing is left to wait for. */
    suspend fun check(app: EssageApp, now: Long = System.currentTimeMillis()): Boolean = showing.withLock {
        val (ids, payments, since) = synchronized(lock) {
            Triple(ids(app, KEY_IDS), ids(app, KEY_PAYMENTS), prefs(app).getLong(KEY_SINCE, 0L))
        }
        if (ids.isEmpty() && payments.isEmpty()) {
            stop(app)
            return true
        }
        val wanted = app.settings.current.bankCards && Settings.canDrawOverlays(app) && now - since in 0..MAX_AGE_MILLIS
        if (wanted && !unlocked(app)) return false
        val recent = if (wanted) {
            // A little before the first one was kept: its own date is when the network took it.
            app.telephony.repository.incomingSmsBefore(Long.MAX_VALUE, MAX_READ, since - MAX_AGE_MILLIS, -1L)
        } else {
            emptyList()
        }
        val unread = recent.filterNot { it.read }.mapTo(HashSet()) { it.id }
        val gone = ArrayList<CompletableDeferred<Unit>>()
        val shown = show(app, app.bankCards.overnight(recent.filter { it.id in ids && it.id in unread }), KEY_IDS, ids, gone) &&
            show(app, app.bankCards.missed(recent, payments intersect unread), KEY_PAYMENTS, payments, gone)
        // Essage stays awake for as long as the cards do.
        withTimeoutOrNull(SHOWN_WAIT_MILLIS) { gone.awaitAll() }
        shown && !hasPending(app)
    }

    /** Shows [card], if there is one, and forgets the [ids] it stands for; false when it must wait. */
    private suspend fun show(app: EssageApp, card: MoneyCard?, key: String, ids: Set<Long>, gone: MutableList<CompletableDeferred<Unit>>): Boolean {
        if (card != null) {
            val done = CompletableDeferred<Unit>()
            // Behind another popup it waits its turn; a code on screen comes first, so try again later.
            val shown = withContext(Dispatchers.Main) {
                // A question can stay up longer than a receiver may run.
                val boost = if (key == KEY_PAYMENTS) IncomingBoost.hold(app) else null
                OtpOverlay.showMoney(
                    app,
                    card,
                    onUnseen = { PopupLog.add(app, "Kept for the unlock: the popup was hidden") },
                    onGone = {
                        IncomingBoost.release(boost)
                        done.complete(Unit)
                    },
                ).also { if (!it) IncomingBoost.release(boost) }
            }
            if (!shown) return false
            gone += done
        }
        forget(app, key, ids)
        return true
    }

    /** Only these: another text may have come meanwhile. */
    private fun forget(app: EssageApp, key: String, ids: Set<Long>) {
        synchronized(lock) {
            val prefs = prefs(app)
            val left = prefs.getStringSet(key, null).orEmpty() - ids.mapTo(HashSet()) { it.toString() }
            prefs.edit { putStringSet(key, left) }
        }
        if (!hasPending(app)) stop(app)
    }

    private fun watch(app: EssageApp) {
        arm(app, RECHECK_MILLIS)
        synchronized(lock) {
            if (unlocks != null) return
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = checkFrom(this, app)
            }
            ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
            unlocks = receiver
        }
    }

    private fun stop(app: EssageApp) {
        app.getSystemService(AlarmManager::class.java)?.cancel(alarm(app))
        synchronized(lock) {
            unlocks?.let { runCatching { app.unregisterReceiver(it) } }
            unlocks = null
        }
    }

    internal fun checkFrom(receiver: BroadcastReceiver, app: EssageApp) {
        // Null when called without a broadcast (tests).
        val pending: BroadcastReceiver.PendingResult? = receiver.goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                if (check(app)) return@launch
                if (!screenOn(app)) {
                    arm(app, RECHECK_MILLIS)
                } else {
                    // While this waits the process runs, and hears about the unlock itself.
                    arm(app, RECHECK_SOON_MILLIS)
                    val end = System.currentTimeMillis() + UNLOCK_WAIT_MILLIS
                    while (!unlocked(app) && System.currentTimeMillis() < end) kotlinx.coroutines.delay(UNLOCK_POLL_MILLIS)
                    if (unlocked(app)) check(app)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not show the night's deposits", e)
                arm(app, RECHECK_MILLIS)
            } finally {
                pending?.finish()
            }
        }
    }

    private const val UNLOCK_POLL_MILLIS = 400L

    /** Never wakes the phone: due while it sleeps, it goes off when something else (the user) wakes it. */
    private fun arm(context: Context, inMillis: Long) {
        context.getSystemService(AlarmManager::class.java)?.set(AlarmManager.RTC, System.currentTimeMillis() + inMillis, alarm(context))
    }

    private fun alarm(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, OvernightDepositsReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun screenOn(context: Context): Boolean = context.getSystemService(PowerManager::class.java)?.isInteractive != false

    private fun unlocked(context: Context): Boolean =
        screenOn(context) && context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != true

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** The alarm behind [OvernightDeposits]. */
class OvernightDepositsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = OvernightDeposits.checkFrom(this, context.essageApp)
}
