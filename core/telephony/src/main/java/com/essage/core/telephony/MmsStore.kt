package com.essage.core.telephony

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.Telephony.Mms
import android.provider.Telephony.Threads
import android.util.Log
import com.essage.core.mms.DeliveryInd
import com.essage.core.mms.MmsAddresses
import com.essage.core.mms.MmsPart
import com.essage.core.mms.NotificationInd
import com.essage.core.mms.RetrieveConf
import com.essage.core.mms.SendConf
import com.essage.core.mms.SendReq

/** What a stored MMS notification needs to be downloaded later. */
internal data class StoredNotification(
    val rowId: Long,
    val threadId: Long,
    val contentLocation: String,
    val transactionId: String,
    val subscriptionId: Int,
    val from: String,
    /** Absolute time (seconds) after which the carrier drops the message; 0 when unknown. */
    val expirySeconds: Long = 0L,
)

/**
 * Writes MMS into the system message store, the way the platform's own Messaging app lays
 * them out: a row in `pdu`, one row per address in `addr` and one per part in `part`.
 * All blocking.
 */
internal class MmsStore(
    private val context: Context,
    private val sims: SubscriptionSimCards,
) {
    private val resolver get() = context.contentResolver

    // region Incoming

    /** Null if this notification was already stored (carriers resend them). */
    fun insertNotification(ind: NotificationInd, subscriptionId: Int): StoredNotification? =
        // Carriers send duplicate pushes milliseconds apart; check-then-insert must be atomic.
        synchronized(notificationLock) { insertNotificationLocked(ind, subscriptionId) }

    private fun insertNotificationLocked(ind: NotificationInd, subscriptionId: Int): StoredNotification? {
        if (findExisting(ind.transactionId, ind.contentLocation) != null) {
            Log.i(TAG, "Duplicate MMS notification ${ind.transactionId}")
            return null
        }
        val from = ind.from?.let(MmsAddresses::normalize)?.takeIf { it.isNotBlank() } ?: UNKNOWN_SENDER
        val threadId = Threads.getOrCreateThreadId(context, from)
        val values = ContentValues().apply {
            put(MmsColumns.THREAD_ID, threadId)
            put(MmsColumns.DATE, nowSeconds())
            put(MmsColumns.MESSAGE_BOX, MmsBox.INBOX)
            put(MmsColumns.READ, 0)
            put(MmsColumns.SEEN, 0)
            put(MmsColumns.MESSAGE_TYPE, MmsMessageType.NOTIFICATION_IND)
            put(MmsColumns.MMS_VERSION, ind.mmsVersion)
            put(MmsColumns.TRANSACTION_ID, ind.transactionId)
            put(MmsColumns.CONTENT_LOCATION, ind.contentLocation)
            put(MmsColumns.MESSAGE_SIZE, ind.messageSize)
            ind.expirySeconds?.let {
                put(MmsColumns.EXPIRY, if (ind.expiryAbsolute) it else System.currentTimeMillis() / 1000L + it)
            }
            ind.messageClass?.let { put(MmsColumns.MESSAGE_CLASS, it) }
            ind.subject?.let {
                put(MmsColumns.SUBJECT, encodeMmsSubject(it))
                put(MmsColumns.SUBJECT_CHARSET, MmsTokens.UTF_8)
            }
            put(MmsColumns.SUBSCRIPTION_ID, subscriptionId)
        }
        val uri = resolver.insert(Mms.Inbox.CONTENT_URI, values) ?: return null
        val rowId = ContentUris.parseId(uri)
        insertAddresses(rowId, listOf(from to MmsAddrColumns.TYPE_FROM))
        val expiry = (values.getAsLong(MmsColumns.EXPIRY) ?: 0L)
        return StoredNotification(rowId, threadId, ind.contentLocation, ind.transactionId, subscriptionId, from, expiry)
    }

    fun notification(rowId: Long): StoredNotification? = resolver.queryList(
        uri = Uri.parse(ProviderUris.mmsMessage(rowId)),
        projection = arrayOf(
            MmsColumns.THREAD_ID,
            MmsColumns.CONTENT_LOCATION,
            MmsColumns.TRANSACTION_ID,
            MmsColumns.SUBSCRIPTION_ID,
            MmsColumns.MESSAGE_TYPE,
            MmsColumns.EXPIRY,
        ),
    ) { c ->
        val location = c.string(MmsColumns.CONTENT_LOCATION)
        if (c.int(MmsColumns.MESSAGE_TYPE) != MmsMessageType.NOTIFICATION_IND || location == null) return@queryList null
        StoredNotification(
            rowId = rowId,
            threadId = c.long(MmsColumns.THREAD_ID),
            contentLocation = location,
            transactionId = c.string(MmsColumns.TRANSACTION_ID).orEmpty(),
            subscriptionId = c.int(MmsColumns.SUBSCRIPTION_ID, -1),
            from = firstAddress(rowId, MmsAddrColumns.TYPE_FROM).orEmpty(),
            expirySeconds = c.long(MmsColumns.EXPIRY),
        )
    }.firstOrNull()

    /**
     * Replaces the notification row [notification] with the downloaded message.
     * Returns what to show the user.
     */
    fun insertRetrieved(conf: RetrieveConf, notification: StoredNotification): IncomingSms? {
        val from = conf.from?.let(MmsAddresses::normalize)?.takeIf { it.isNotBlank() }
            ?: notification.from.ifBlank { UNKNOWN_SENDER }
        val to = conf.to.map(MmsAddresses::normalize).filter { it.isNotBlank() }
        val cc = conf.cc.map(MmsAddresses::normalize).filter { it.isNotBlank() }
        val participants = threadParticipants(from, to + cc, notification.subscriptionId)
        val threadId = Threads.getOrCreateThreadId(context, participants.toSet())
        val received = nowSeconds()

        val values = ContentValues().apply {
            put(MmsColumns.THREAD_ID, threadId)
            put(MmsColumns.DATE, received)
            conf.dateSeconds?.let { put(MmsColumns.DATE_SENT, it) }
            put(MmsColumns.MESSAGE_BOX, MmsBox.INBOX)
            put(MmsColumns.READ, 0)
            put(MmsColumns.SEEN, 0)
            put(MmsColumns.MESSAGE_TYPE, MmsMessageType.RETRIEVE_CONF)
            put(MmsColumns.MMS_VERSION, conf.mmsVersion)
            conf.messageId?.let { put(MmsColumns.MESSAGE_ID, it) }
            put(MmsColumns.TRANSACTION_ID, conf.transactionId ?: notification.transactionId)
            put(MmsColumns.CONTENT_LOCATION, notification.contentLocation)
            put(MmsColumns.CONTENT_TYPE, conf.contentType)
            conf.subject?.let {
                put(MmsColumns.SUBJECT, encodeMmsSubject(it))
                put(MmsColumns.SUBJECT_CHARSET, MmsTokens.UTF_8)
            }
            put(MmsColumns.MESSAGE_SIZE, conf.parts.sumOf { it.data.size }.toLong())
            put(MmsColumns.TEXT_ONLY, if (conf.parts.all { it.isTextOrSmil() }) 1 else 0)
            put(MmsColumns.SUBSCRIPTION_ID, notification.subscriptionId)
        }
        val uri = resolver.insert(Mms.Inbox.CONTENT_URI, values) ?: return null
        val rowId = ContentUris.parseId(uri)
        try {
            insertAddresses(
                rowId,
                listOf(from to MmsAddrColumns.TYPE_FROM) +
                    to.map { it to MmsAddrColumns.TYPE_TO } +
                    cc.map { it to MmsAddrColumns.TYPE_CC },
            )
            insertParts(rowId, conf.parts)
        } catch (e: Exception) {
            // Don't leave a half-written message behind: the notification is kept, so a retry
            // would otherwise add a second copy next to this broken one.
            Log.e(TAG, "Could not store downloaded MMS ${notification.rowId}", e)
            runCatching { deleteRow(rowId) }
            return null
        }
        deleteRow(notification.rowId)

        val text = conf.parts.filter { it.contentType.equals(MmsPartColumns.TEXT_PLAIN, true) }
            .mapNotNull { it.text() }
            .joinToString("\n")
        return IncomingSms(
            messageId = rowId,
            threadId = threadId,
            address = from,
            body = text.ifEmpty { conf.subject.orEmpty() },
            dateMillis = received * 1000L,
            subscriptionId = notification.subscriptionId,
            isMms = true,
            attachmentCount = conf.parts.count { !it.isTextOrSmil() },
        )
    }

    /** Records a delivery report against the sent message it is about. */
    fun applyDeliveryReport(ind: DeliveryInd) {
        val messageId = ind.messageId ?: return
        val values = ContentValues().apply { put(MmsColumns.STATUS, ind.status) }
        resolver.update(Mms.CONTENT_URI, values, "${MmsColumns.MESSAGE_ID} = ?", arrayOf(messageId))
    }

    // endregion

    // region Outgoing

    fun insertOutgoing(req: SendReq, threadId: Long, subscriptionId: Int): Long {
        val values = ContentValues().apply {
            put(MmsColumns.THREAD_ID, threadId)
            put(MmsColumns.DATE, req.dateSeconds ?: nowSeconds())
            put(MmsColumns.MESSAGE_BOX, MmsBox.OUTBOX)
            put(MmsColumns.READ, 1)
            put(MmsColumns.SEEN, 1)
            put(MmsColumns.MESSAGE_TYPE, MmsMessageType.SEND_REQ)
            put(MmsColumns.MMS_VERSION, req.mmsVersion)
            put(MmsColumns.TRANSACTION_ID, req.transactionId)
            put(MmsColumns.CONTENT_TYPE, MULTIPART_RELATED)
            put(MmsColumns.MESSAGE_CLASS, req.messageClass)
            put(MmsColumns.PRIORITY, MmsTokens.PRIORITY_NORMAL)
            put(MmsColumns.DELIVERY_REPORT, if (req.deliveryReport) MmsTokens.YES else MmsTokens.NO)
            put(MmsColumns.READ_REPORT, if (req.readReport) MmsTokens.YES else MmsTokens.NO)
            req.expirySeconds?.let { put(MmsColumns.EXPIRY, it) }
            req.subject?.let {
                put(MmsColumns.SUBJECT, encodeMmsSubject(it))
                put(MmsColumns.SUBJECT_CHARSET, MmsTokens.UTF_8)
            }
            put(MmsColumns.MESSAGE_SIZE, req.parts.sumOf { it.data.size }.toLong())
            put(MmsColumns.TEXT_ONLY, if (req.parts.all { it.isTextOrSmil() }) 1 else 0)
            put(MmsColumns.SUBSCRIPTION_ID, subscriptionId)
        }
        val uri = resolver.insert(Mms.CONTENT_URI, values) ?: error("Could not write MMS to the outbox")
        val rowId = ContentUris.parseId(uri)
        insertAddresses(
            rowId,
            listOf(MmsAddrColumns.INSERT_ADDRESS_TOKEN to MmsAddrColumns.TYPE_FROM) +
                req.to.map { MmsAddresses.normalize(it) to MmsAddrColumns.TYPE_TO },
        )
        try {
            insertParts(rowId, req.parts)
        } catch (e: Exception) {
            runCatching { deleteRow(rowId) }
            throw e
        }
        return rowId
    }

    fun markSent(rowId: Long, conf: SendConf?) {
        val values = ContentValues().apply {
            put(MmsColumns.MESSAGE_BOX, MmsBox.SENT)
            put(MmsColumns.DATE, nowSeconds())
            conf?.messageId?.let { put(MmsColumns.MESSAGE_ID, it) }
            conf?.let { put(MmsColumns.RESPONSE_STATUS, it.responseStatus) }
        }
        update(rowId, values)
    }

    fun markFailed(rowId: Long, responseStatus: Int? = null) {
        val values = ContentValues().apply {
            put(MmsColumns.MESSAGE_BOX, MmsBox.FAILED)
            responseStatus?.let { put(MmsColumns.RESPONSE_STATUS, it) }
        }
        update(rowId, values)
    }

    // endregion

    // region Helpers

    /**
     * Who the thread is with: just the sender for a one-to-one message, otherwise everyone
     * except us. Our own number is only known when the SIM exposes it, so a lone "to" is
     * always taken to be us.
     */
    private fun threadParticipants(from: String, recipients: List<String>, subscriptionId: Int): List<String> {
        if (recipients.size <= 1) return listOf(from)
        val own = ownNumbers(subscriptionId)
        val others = recipients.filterNot { address -> own.any { samePhoneNumber(context, it, address) } }
        // Without our number we can't tell which recipient we are; keep the group intact.
        return (listOf(from) + others).distinct()
    }

    private fun ownNumbers(@Suppress("UNUSED_PARAMETER") subscriptionId: Int): List<String> = sims.ownNumbers()

    private fun insertAddresses(rowId: Long, addresses: List<Pair<String, Int>>) {
        val uri = Uri.parse(ProviderUris.mmsAddr(rowId))
        addresses.forEach { (address, type) ->
            val values = ContentValues().apply {
                put(MmsAddrColumns.ADDRESS, address)
                put(MmsAddrColumns.TYPE, type)
                put(MmsAddrColumns.CHARSET, MmsTokens.UTF_8)
            }
            resolver.insert(uri, values)
        }
    }

    /**
     * Writes the part rows in one batch (one provider round trip instead of one per part),
     * then streams the data of the non-text parts into the URIs the batch returned. A provider
     * that rejects batches gets the parts one by one.
     */
    private fun insertParts(rowId: Long, parts: List<MmsPart>) {
        val uri = Uri.parse(ProviderUris.mmsParts(rowId))
        val rows = parts.map { partValues(rowId, it) }
        val inserted: List<Uri> = try {
            val ops = ArrayList(rows.map { ContentProviderOperation.newInsert(uri).withValues(it).build() })
            resolver.applyBatch(MMS_AUTHORITY, ops).map { it.uri ?: error("Could not store an MMS part") }
        } catch (e: Exception) {
            Log.w(TAG, "Batch insert of MMS parts failed, inserting one by one", e)
            // A batch can stop half way; start the parts over so none is stored twice.
            resolver.delete(uri, null, null)
            // Fail rather than skip: a message missing a part looks complete but isn't.
            rows.map { resolver.insert(uri, it) ?: error("Could not store an MMS part") }
        }
        parts.forEachIndexed { i, part ->
            if (part.isTextOrSmil()) return@forEachIndexed
            val out = resolver.openOutputStream(inserted[i]) ?: error("Could not open an MMS part for writing")
            out.use { it.write(part.data) }
        }
    }

    private fun partValues(rowId: Long, part: MmsPart) = ContentValues().apply {
        put(MmsPartColumns.MESSAGE_ID, rowId)
        put(MmsPartColumns.CONTENT_TYPE, part.contentType)
        part.contentId?.let { put(MmsPartColumns.CONTENT_ID, "<$it>") }
        part.contentLocation?.let { put(MmsPartColumns.CONTENT_LOCATION, it) }
        part.name?.let { put(MmsPartColumns.NAME, it) }
        part.fileName?.let { put(MmsPartColumns.FILE_NAME, it) }
        if (part.isTextOrSmil()) {
            put(MmsPartColumns.CHARSET, MmsTokens.UTF_8)
            put(MmsPartColumns.TEXT, part.text() ?: part.data.toString(Charsets.UTF_8))
        } else {
            part.charset?.let { put(MmsPartColumns.CHARSET, it) }
        }
    }

    /** A row for the same message: same transaction or same server location (kept after download). */
    private fun findExisting(transactionId: String, contentLocation: String): Long? = resolver.queryList(
        uri = Mms.CONTENT_URI,
        projection = arrayOf(MmsColumns.ID),
        selection = "${MmsColumns.TRANSACTION_ID} = ? OR ${MmsColumns.CONTENT_LOCATION} = ?",
        selectionArgs = arrayOf(transactionId, contentLocation),
    ) { it.long(MmsColumns.ID) }.firstOrNull()

    private fun firstAddress(rowId: Long, type: Int): String? = resolver.queryList(
        uri = Uri.parse(ProviderUris.mmsAddr(rowId)),
        projection = arrayOf(MmsAddrColumns.ADDRESS),
        selection = "${MmsAddrColumns.TYPE} = ?",
        selectionArgs = arrayOf(type.toString()),
    ) { it.string(MmsAddrColumns.ADDRESS) }.firstOrNull()

    private fun update(rowId: Long, values: ContentValues) {
        resolver.update(Uri.parse(ProviderUris.mmsMessage(rowId)), values, null, null)
    }

    fun deleteRow(rowId: Long) {
        resolver.delete(Uri.parse(ProviderUris.mmsMessage(rowId)), null, null)
    }

    private fun nowSeconds() = System.currentTimeMillis() / 1000L

    // endregion

    companion object {
        private val notificationLock = Any()
        const val MULTIPART_RELATED = "application/vnd.wap.multipart.related"
        private const val MMS_AUTHORITY = "mms"
        private const val UNKNOWN_SENDER = "Unknown"
    }
}

internal fun MmsPart.isTextOrSmil(): Boolean =
    contentType.equals(MmsPartColumns.TEXT_PLAIN, ignoreCase = true) ||
        contentType.equals(MmsPartColumns.SMIL, ignoreCase = true)

/**
 * The platform stores `sub` as the subject's encoded bytes read as ISO-8859-1 (that is how its
 * own PduPersister writes it), with `sub_cs` naming the real charset. Writing plain Unicode
 * here would show up as mojibake in other messaging apps.
 */
internal fun encodeMmsSubject(subject: String): String =
    String(subject.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)

/** Reverse of [encodeMmsSubject]; also accepts plain text written by earlier versions of this app. */
internal fun decodeMmsSubject(stored: String?, charset: Int): String? {
    if (stored == null) return null
    // Anything above 0xFF can't be ISO-8859-1 bytes: it is already real text.
    if (stored.any { it.code > 0xFF }) return stored
    val target = when (charset) {
        MmsTokens.UTF_8 -> Charsets.UTF_8
        MmsTokens.ISO_8859_1 -> return stored
        MmsTokens.US_ASCII -> return stored
        MmsTokens.UTF_16 -> Charsets.UTF_16
        MmsTokens.UTF_16BE -> Charsets.UTF_16BE
        else -> return stored
    }
    val bytes = stored.toByteArray(Charsets.ISO_8859_1)
    return try {
        target.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: java.nio.charset.CharacterCodingException) {
        stored
    }
}
