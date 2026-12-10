package com.essage.core.telephony

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Threads
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import com.essage.core.mms.AcknowledgeInd
import com.essage.core.mms.DeliveryInd
import com.essage.core.mms.MmsAddresses
import com.essage.core.mms.MmsParseException
import com.essage.core.mms.MmsPart
import com.essage.core.mms.MmsPdu
import com.essage.core.mms.MmsStatus
import com.essage.core.mms.NotificationInd
import com.essage.core.mms.NotifyRespInd
import com.essage.core.mms.Pdu
import com.essage.core.mms.ResponseStatus
import com.essage.core.mms.RetrieveStatus
import com.essage.core.mms.RetrieveConf
import com.essage.core.mms.SendConf
import com.essage.core.mms.SendReq
import com.essage.core.mms.Smil
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Incoming MMS notifications whose download is in flight, so the UI can say so. */
internal object MmsDownloads {
    private val running = ConcurrentHashMap.newKeySet<Long>()

    fun isRunning(rowId: Long) = rowId in running

    fun set(context: Context, rowId: Long, value: Boolean) {
        val changed = if (value) running.add(rowId) else running.remove(rowId)
        if (changed) context.contentResolver.notifyChange(Mms.CONTENT_URI, null)
    }
}

/**
 * What a finished download turned into: the stored [message], or [waiting] when it failed and
 * the user should be offered a tap-to-download. Both null when there is nothing to report.
 */
internal class DownloadOutcome(val message: IncomingSms? = null, val waiting: WaitingMms? = null)

/**
 * The addresses to MMS: trimmed, distinct, without our own numbers (e.g. a group thread that
 * picked up our own number). A note to self has only our number, so it is kept then.
 */
internal fun outgoingRecipients(addresses: List<String>, isOwn: (String) -> Boolean): List<String> {
    val all = addresses.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    return all.filterNot(isOwn).ifEmpty { all }
}

/** How long a started download may stay silent before it is treated as lost. */
internal const val DOWNLOAD_TIMEOUT_MILLIS = 3 * 60 * 1000L

/** Automatic retries of a download that never reported back (the user can still tap to retry). */
internal const val MAX_DOWNLOAD_RETRIES = 1

/** What to do with a download that went silent. */
internal enum class DownloadTimeoutAction { RETRY, GIVE_UP }

/**
 * Retry while the carrier still holds the message (a retry needs a full timeout's worth of time
 * before [expirySeconds], 0 meaning unknown) and the retry budget is not spent.
 */
internal fun downloadTimeoutAction(retriesDone: Int, expirySeconds: Long, nowSeconds: Long): DownloadTimeoutAction {
    val timeLeftOk = expirySeconds <= 0L || nowSeconds + DOWNLOAD_TIMEOUT_MILLIS / 1000L < expirySeconds
    return if (retriesDone < MAX_DOWNLOAD_RETRIES && timeLeftOk) DownloadTimeoutAction.RETRY else DownloadTimeoutAction.GIVE_UP
}

/**
 * MMS over the platform's MMS service: we build and parse the PDUs, the system does the
 * carrier HTTP and APN work. Downloads and sends report back to [MmsResultReceiver].
 */
internal class MmsTransport(
    private val context: Context,
    private val store: MmsStore,
    private val options: TelephonyOptions,
    private val sims: SubscriptionSimCards,
    /** An MMS went to the radio: the outbox starts timing its answer. */
    private val onHandedOff: () -> Unit = {},
    /** The radio refused an MMS. */
    private val onSendFailed: (rowId: Long) -> Unit = {},
    /** An MMS went out. */
    private val onSendSucceeded: (rowId: Long) -> Unit = {},
) : IncomingMmsProcessor, MmsSender {

    /**
     * Told when a download never reported back and the retries ran out, so the user can be offered
     * a tap-to-download. Set by the wiring once the listeners exist.
     */
    @Volatile
    var onDownloadGaveUp: (suspend (WaitingMms) -> Unit)? = null

    private val watchdogScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val watchdogs = ConcurrentHashMap<Long, Job>()

    /** The latest attempt per download, so a result of an older (timed out) attempt can be told apart. */
    private val attempts = ConcurrentHashMap<Long, Int>()

    // region Incoming

    override fun process(intent: Intent): WaitingMms? {
        val data = intent.getByteArrayExtra(EXTRA_PDU_DATA) ?: return null
        val subscriptionId = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            intent.getIntExtra(LEGACY_SUBSCRIPTION_EXTRA, -1),
        )
        val pdu = try {
            MmsPdu.parse(data)
        } catch (e: MmsParseException) {
            Log.w(TAG, "Unreadable WAP push PDU", e)
            return null
        }
        when (pdu) {
            is NotificationInd -> {
                val stored = store.insertNotification(pdu, subscriptionId) ?: return null
                val waiting = WaitingMms(
                    messageId = stored.rowId,
                    threadId = stored.threadId,
                    address = stored.from,
                    subject = pdu.subject,
                    sizeBytes = pdu.messageSize,
                    subscriptionId = stored.subscriptionId,
                    dateMillis = System.currentTimeMillis(),
                )
                // A download that can't even start is offered to the user like a waiting one.
                if (options.autoDownloadMms && startDownload(stored)) return null
                return waiting
            }
            is DeliveryInd -> store.applyDeliveryReport(pdu)
            else -> Log.i(TAG, "Ignoring WAP push ${pdu::class.simpleName}")
        }
        return null
    }

    override suspend fun download(messageId: Long) {
        withContext(Dispatchers.IO) {
            val stored = store.notification(messageId) ?: return@withContext
            startDownload(stored)
        }
    }

    /** False when the download could not be started. */
    private fun startDownload(notification: StoredNotification, retriesDone: Int = 0): Boolean {
        if (MmsDownloads.isRunning(notification.rowId)) return true
        val file = MmsFiles.newFile(context, "download")
        val intent = resultIntent(ACTION_DOWNLOADED, notification.rowId, file)
            .putExtra(EXTRA_SUBSCRIPTION, notification.subscriptionId)
            .putExtra(EXTRA_ATTEMPT, retriesDone)
        try {
            attempts[notification.rowId] = retriesDone
            MmsDownloads.set(context, notification.rowId, true)
            requireMmsPermission()
            smsManagerFor(context, notification.subscriptionId).downloadMultimediaMessage(
                context,
                notification.contentLocation,
                MmsFiles.uriFor(context, file),
                null,
                pendingBroadcast(intent, notification.rowId),
            )
            watchDownload(notification.rowId, retriesDone)
            return true
        } catch (e: RuntimeException) {
            Log.e(TAG, "Starting MMS download ${notification.rowId} failed", e)
            attempts.remove(notification.rowId)
            MmsDownloads.set(context, notification.rowId, false)
            file.delete()
            return false
        }
    }

    /** Starts the timer that catches a download whose result never arrives (the system dropped it). */
    private fun watchDownload(rowId: Long, retriesDone: Int) {
        val job = watchdogScope.launch {
            delay(DOWNLOAD_TIMEOUT_MILLIS)
            watchdogs.remove(rowId)
            try {
                onDownloadTimeout(rowId, retriesDone)
            } catch (e: Exception) {
                Log.w(TAG, "Download watchdog for MMS $rowId failed", e)
            }
        }
        watchdogs.put(rowId, job)?.cancel()
    }

    private suspend fun onDownloadTimeout(rowId: Long, retriesDone: Int) {
        if (!MmsDownloads.isRunning(rowId)) return
        Log.w(TAG, "MMS download $rowId got no result in ${DOWNLOAD_TIMEOUT_MILLIS / 1000} s")
        // Let go of the stuck download first, so the retry (or the user's tap) can start a new one.
        MmsDownloads.set(context, rowId, false)
        val notification = store.notification(rowId) ?: return // already stored or deleted
        val action = downloadTimeoutAction(retriesDone, notification.expirySeconds, System.currentTimeMillis() / 1000L)
        if (action == DownloadTimeoutAction.RETRY && startDownload(notification, retriesDone + 1)) return
        onDownloadGaveUp?.invoke(waitingFor(notification))
    }

    /**
     * Result of [startDownload]. A failure is reported as [DownloadOutcome.waiting], so the user
     * gets a tap-to-download instead of a stub that silently stays unread.
     */
    fun onDownloaded(rowId: Long, file: File?, resultCode: Int, attempt: Int = Int.MAX_VALUE): DownloadOutcome {
        // Late result of an attempt the watchdog already replaced by a retry that is still running.
        val stale = attempt < (attempts[rowId] ?: 0)
        // A late result and the retry's result can arrive together; only one may store the message.
        return synchronized(downloadResultLock) { handleDownloaded(rowId, file, resultCode, stale) }
    }

    private fun handleDownloaded(rowId: Long, file: File?, resultCode: Int, stale: Boolean): DownloadOutcome {
        var stored = false
        try {
            val notification = store.notification(rowId) ?: return DownloadOutcome()
            // A stale failure says nothing about the retry in flight: don't offer a tap-to-download yet.
            val failed = if (stale) DownloadOutcome() else DownloadOutcome(waiting = waitingFor(notification))
            val bytes = file?.takeIf { it.exists() }?.readBytes()
            if (resultCode != Activity.RESULT_OK || bytes == null || bytes.isEmpty()) {
                Log.w(TAG, "MMS download $rowId failed with result $resultCode")
                return failed
            }
            val conf = try {
                MmsPdu.parse(bytes) as? RetrieveConf
            } catch (e: MmsParseException) {
                Log.w(TAG, "Downloaded MMS $rowId is unreadable", e)
                null
            } ?: return failed
            if (conf.partial) Log.w(TAG, "Downloaded MMS $rowId is damaged; keeping the ${conf.parts.size} readable part(s)")
            // An error status means the carrier still holds the message: keep the notification
            // (so it can be retried) and don't tell the MMSC we have it.
            val status = conf.retrieveStatus
            if (status != null && status != RetrieveStatus.OK) {
                Log.w(TAG, "MMS $rowId retrieve status ${"%02x".format(status)}")
                return failed
            }
            val message = store.insertRetrieved(conf, notification)
            if (message == null) {
                // Nothing was stored, so don't acknowledge: the carrier would delete the message.
                Log.w(TAG, "Downloaded MMS $rowId could not be stored")
                return failed
            }
            stored = true
            acknowledge(notification, conf)
            return DownloadOutcome(message = message)
        } finally {
            file?.let { MmsFiles.release(context, it) }
            // A stale failure leaves the running retry (its watchdog and "downloading" state) alone.
            if (!stale || stored) {
                watchdogs.remove(rowId)?.cancel()
                attempts.remove(rowId)
                MmsDownloads.set(context, rowId, false)
            }
        }
    }

    private fun waitingFor(notification: StoredNotification) = WaitingMms(
        messageId = notification.rowId,
        threadId = notification.threadId,
        address = notification.from,
        subject = null,
        sizeBytes = 0,
        subscriptionId = notification.subscriptionId,
        dateMillis = System.currentTimeMillis(),
    )

    /** Tells the carrier we have the message so it stops re-sending the notification. */
    private fun acknowledge(notification: StoredNotification, conf: RetrieveConf) {
        val ack: Pdu = if (conf.transactionId != null && conf.transactionId != notification.transactionId) {
            AcknowledgeInd(transactionId = conf.transactionId!!)
        } else {
            NotifyRespInd(
                transactionId = notification.transactionId,
                status = MmsStatus.RETRIEVED,
            )
        }
        try {
            val file = MmsFiles.newFile(context, "ack")
            file.writeBytes(MmsPdu.encode(ack))
            smsManagerFor(context, notification.subscriptionId).sendMultimediaMessage(
                context,
                MmsFiles.uriFor(context, file),
                null,
                null,
                pendingBroadcast(resultIntent(ACTION_ACK_SENT, notification.rowId, file), notification.rowId),
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Sending MMS acknowledgement failed", e)
        }
    }

    // endregion

    // region Outgoing

    override suspend fun send(
        addresses: List<String>,
        text: String,
        attachments: List<OutgoingAttachment>,
        subscriptionId: Int,
    ): Long = withContext(Dispatchers.IO) {
        // Record the SIM the message really goes out on, not "unknown" for the default one.
        val sim = SmsRules.effectiveSubscriptionId(
            subscriptionId,
            sims.defaultSmsSubscriptionId(),
            if (subscriptionId >= 0) emptyList() else sims.active().map { it.subscriptionId },
        )
        // Read once: this asks the carrier config, and parts and the final size check both need it.
        val limits = MmsLimits.forSubscription(context, sim)
        val own = sims.ownNumbers()
        val recipients = outgoingRecipients(addresses) { address -> own.any { samePhoneNumber(context, it, address) } }
        require(recipients.isNotEmpty()) { "No recipients" }
        require(text.isNotBlank() || attachments.isNotEmpty()) { "Nothing to send" }

        val parts = buildParts(text, attachments, limits)
        val req = SendReq(
            transactionId = "T" + UUID.randomUUID().toString().replace("-", "").take(15),
            to = recipients.map(MmsAddresses::toPdu),
            dateSeconds = System.currentTimeMillis() / 1000L,
            deliveryReport = options.deliveryReports,
            parts = parts,
        )
        val pdu = MmsPdu.encode(req)
        if (pdu.size > limits.maxMessageBytes) {
            throw AttachmentTooLargeException("Too large for one MMS; send fewer or smaller attachments")
        }
        val threadId = Threads.getOrCreateThreadId(context, recipients.toSet())
        val rowId = store.insertOutgoing(req, threadId, sim)

        val file = MmsFiles.newFile(context, "send")
        try {
            requireMmsPermission()
            file.writeBytes(pdu)
            smsManagerFor(context, sim).sendMultimediaMessage(
                context,
                MmsFiles.uriFor(context, file),
                null,
                null,
                pendingBroadcast(resultIntent(ACTION_SENT, rowId, file), rowId),
            )
        } catch (e: RuntimeException) {
            Log.e(TAG, "Sending MMS $rowId failed", e)
            file.delete()
            store.markFailed(rowId)
        }
        onHandedOff()
        rowId
    }

    private fun buildParts(text: String, attachments: List<OutgoingAttachment>, limits: MmsLimits): List<MmsPart> {
        val textBytes = text.toByteArray(Charsets.UTF_8)
        // Files that go out byte for byte are read first: what they take is gone before the
        // pictures share out the rest (null marks a picture still to be fitted).
        val fixed: List<ByteArray?> = attachments.map { attachment ->
            if (AttachmentRules.isShrinkable(attachment.contentType)) null
            else MmsMedia.readBytes(context, attachment.uri, limits.maxMessageBytes)
        }
        val budget = MmsMedia.budgetPerAttachment(limits, textBytes.size, fixed.count { it == null }, fixed.sumOf { it?.size ?: 0 })
        val media = attachments.mapIndexed { index, attachment ->
            val (data, type) = fixed[index]?.let { it to attachment.contentType }
                ?: MmsMedia.fitImage(context, attachment.uri, attachment.contentType, budget, limits)
            if (data.size > limits.maxMessageBytes) {
                throw AttachmentTooLargeException("This file is too large to send by MMS")
            }
            val name = attachment.name ?: MmsMedia.displayName(context, attachment.uri) ?: "attachment$index"
            // The encoder only writes Content-Disposition for parts with a file name.
            MmsPart(contentType = type, data = data, name = name, fileName = name.takeIf { limits.contentDisposition })
        }
        val textPart = textBytes.takeIf { text.isNotBlank() }?.let {
            MmsPart(contentType = MmsPartColumns.TEXT_PLAIN, data = it, charset = MmsTokens.UTF_8)
        }
        val content = Smil.withLocations(media + listOfNotNull(textPart))
        return listOf(Smil.build(content)) + content
    }

    /** Result of a send; moves the row to Sent or Failed. */
    fun onSent(rowId: Long, file: File?, resultCode: Int, response: ByteArray?) {
        file?.let { MmsFiles.release(context, it) }
        val conf = response?.let {
            try {
                MmsPdu.parse(it) as? SendConf
            } catch (e: MmsParseException) {
                null
            }
        }
        val ok = resultCode == Activity.RESULT_OK && (conf == null || ResponseStatus.isOk(conf.responseStatus))
        if (ok) {
            store.markSent(rowId, conf)
            onSendSucceeded(rowId)
        } else {
            Log.w(TAG, "MMS $rowId failed: result $resultCode, response ${conf?.responseStatus}")
            store.markFailed(rowId, conf?.responseStatus)
            onSendFailed(rowId)
        }
    }

    // endregion

    private fun requireMmsPermission() {
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("SEND_SMS not granted")
        }
    }

    private fun resultIntent(action: String, rowId: Long, file: File): Intent =
        Intent(context, MmsResultReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse(ProviderUris.mmsMessage(rowId)).buildUpon().appendPath(action).build())
            .putExtra(EXTRA_ROW_ID, rowId)
            .putExtra(EXTRA_FILE, file.absolutePath)

    // The MMS service fills in result extras (the send-conf PDU), which needs a mutable intent.
    // Safe: the intent is explicit and the receiver is not exported.
    private fun pendingBroadcast(intent: Intent, rowId: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCodes.incrementAndGet() xor rowId.toInt(),
            intent,
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        const val ACTION_DOWNLOADED = "com.essage.core.telephony.MMS_DOWNLOADED"
        const val ACTION_SENT = "com.essage.core.telephony.MMS_SENT"
        const val ACTION_ACK_SENT = "com.essage.core.telephony.MMS_ACK_SENT"
        const val EXTRA_ROW_ID = "row_id"
        const val EXTRA_FILE = "file"
        const val EXTRA_SUBSCRIPTION = "subscription_id"
        const val EXTRA_ATTEMPT = "attempt"

        private const val EXTRA_PDU_DATA = "data"
        private const val LEGACY_SUBSCRIPTION_EXTRA = "subscription"
        private val downloadResultLock = Any()
        private val requestCodes = AtomicInteger((System.currentTimeMillis() and 0xFFFF).toInt())
    }
}

/** Results of MMS downloads and sends from the system MMS service. */
// Public: the manifest instantiates it by name.
class MmsResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val rowId = intent.getLongExtra(MmsTransport.EXTRA_ROW_ID, -1L)
        val action = intent.action ?: return
        val result = resultCode
        val telephony = Telephony.create(context)
        val transport = telephony.transport
        val file = MmsFiles.fileFromPath(context, intent.getStringExtra(MmsTransport.EXTRA_FILE))
        val pending = goAsync()
        scope.launch {
            try {
                when (action) {
                    MmsTransport.ACTION_DOWNLOADED -> {
                        val outcome = transport.onDownloaded(
                            rowId, file, result, intent.getIntExtra(MmsTransport.EXTRA_ATTEMPT, Int.MAX_VALUE),
                        )
                        outcome.message?.let { telephony.incomingListener?.onIncoming(it) }
                        outcome.waiting?.let { telephony.waitingListener?.onWaiting(it) }
                    }
                    MmsTransport.ACTION_SENT ->
                        transport.onSent(rowId, file, result, intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA))
                    MmsTransport.ACTION_ACK_SENT -> file?.let { MmsFiles.release(context, it) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Handling $action for MMS $rowId failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
