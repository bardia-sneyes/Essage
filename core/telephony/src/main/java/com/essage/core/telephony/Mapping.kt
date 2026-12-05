package com.essage.core.telephony

/*
 * Pure mapping helpers (no Android types) so they can be unit tested on the JVM.
 */

internal fun smsDirection(type: Int): Direction =
    if (type == SmsType.INBOX) Direction.Incoming else Direction.Outgoing

internal fun smsMessageStatus(type: Int, status: Int): MessageStatus = when (type) {
    SmsType.INBOX -> MessageStatus.Received
    SmsType.SENT -> if (status == SmsStatus.COMPLETE) MessageStatus.Delivered else MessageStatus.Sent
    SmsType.OUTBOX, SmsType.QUEUED -> MessageStatus.Sending
    SmsType.FAILED -> MessageStatus.Failed
    // Drafts are not really sent yet; show them as pending.
    else -> MessageStatus.Sending
}

internal fun mmsDirection(box: Int): Direction =
    if (box == MmsBox.INBOX) Direction.Incoming else Direction.Outgoing

internal fun mmsMessageStatus(box: Int, status: Int = 0): MessageStatus = when (box) {
    MmsBox.INBOX -> MessageStatus.Received
    MmsBox.SENT -> if (status == MmsTokens.STATUS_RETRIEVED) MessageStatus.Delivered else MessageStatus.Sent
    MmsBox.FAILED -> MessageStatus.Failed
    else -> MessageStatus.Sending
}

/** MMS `date` is stored in seconds. */
internal fun mmsDateToMillis(seconds: Long): Long = seconds * 1000L

/**
 * `exp` holds either an absolute time in seconds or, from carriers using the relative form,
 * a number of seconds from now. Anything before 2001 must be relative.
 */
internal fun mmsExpiryToMillis(value: Long, nowMillis: Long = System.currentTimeMillis()): Long =
    if (value < 1_000_000_000L) nowMillis + value * 1000L else value * 1000L

/**
 * True for sender ids that can't be phone numbers (e.g. "BANK-ALERT", email gateways),
 * which should not be looked up in contacts.
 */
internal fun isAlphanumericAddress(address: String): Boolean = address.any { it.isLetter() }

/** Parses the space-separated `recipient_ids` column of the threads table. */
internal fun parseRecipientIds(raw: String?): List<Long> =
    raw.orEmpty().split(' ').mapNotNull { it.trim().toLongOrNull() }

/** Oldest first; SMS before MMS on equal dates, then by id, for a stable order. */
internal val MessageOrder: Comparator<Message> =
    compareBy<Message>({ it.dateMillis }, { it.isMms }, { it.id })

/** One PDU of an incoming SMS, reduced to what we need. */
internal data class SmsPart(
    val address: String,
    val body: String,
    val timestampMillis: Long,
)

/** Parts of the same sender joined into one message. */
internal data class JoinedSms(
    val address: String,
    val body: String,
    val timestampMillis: Long,
    /** Index in the input of the first part of this message. */
    val firstIndex: Int,
)

/**
 * Groups parts by originating address (keeping first-seen order), joins their bodies in
 * arrival order and takes the timestamp of the first part.
 */
internal fun joinParts(parts: List<SmsPart>): List<JoinedSms> {
    val groups = LinkedHashMap<String, MutableList<IndexedValue<SmsPart>>>()
    parts.withIndex().forEach { indexed ->
        groups.getOrPut(indexed.value.address) { mutableListOf() }.add(indexed)
    }
    return groups.map { (address, group) ->
        val first = group.first()
        JoinedSms(
            address = address,
            body = group.joinToString(separator = "") { it.value.body },
            timestampMillis = first.value.timestampMillis,
            firstIndex = first.index,
        )
    }
}

/**
 * Converts the status of a delivery report PDU into a provider `status` value
 * ([SmsStatus.COMPLETE], [SmsStatus.PENDING] or [SmsStatus.FAILED]).
 *
 * For 3GPP the value is the TP-Status octet. For 3GPP2 the framework packs the CDMA
 * error class in bits 24-25 and the status code in bits 16-21.
 */
internal fun deliveryReportStatus(rawStatus: Int, is3gpp2: Boolean): Int {
    if (is3gpp2) {
        val errorClass = (rawStatus shr 24) and 0x03
        val statusCode = (rawStatus shr 16) and 0x3f
        return when (errorClass) {
            CDMA_ERROR_NONE ->
                if (statusCode == CDMA_STATUS_DELIVERED) SmsStatus.COMPLETE else SmsStatus.PENDING
            CDMA_ERROR_TEMPORARY -> SmsStatus.PENDING
            else -> SmsStatus.FAILED
        }
    }
    return when {
        rawStatus >= TP_STATUS_FAILED_MIN -> SmsStatus.FAILED
        rawStatus >= TP_STATUS_PENDING_MIN -> SmsStatus.PENDING
        else -> SmsStatus.COMPLETE
    }
}

private const val CDMA_ERROR_NONE = 0
private const val CDMA_ERROR_TEMPORARY = 2
private const val CDMA_STATUS_DELIVERED = 2
private const val TP_STATUS_PENDING_MIN = 0x20
private const val TP_STATUS_FAILED_MIN = 0x40

/** What to write after a part of a multipart SMS reported its send result. */
internal enum class SendOutcome { Pending, Sent, Failed }

/** Part results reported so far for one multipart message. */
internal data class PartProgress(val reported: Int, val failed: Boolean)

/** Where [PartTracker] keeps progress. Must be thread-safe or used under the tracker's lock. */
internal interface PartProgressStore {
    fun load(messageId: Long): PartProgress?
    fun save(messageId: Long, progress: PartProgress)
    fun remove(messageId: Long)
}

internal class InMemoryPartProgressStore : PartProgressStore {
    private val states = HashMap<Long, PartProgress>()
    override fun load(messageId: Long): PartProgress? = states[messageId]
    override fun save(messageId: Long, progress: PartProgress) {
        states[messageId] = progress
    }
    override fun remove(messageId: Long) {
        states.remove(messageId)
    }
}

/**
 * Tracks send results of multipart messages: a message is sent once every part reported
 * success, and failed as soon as any part fails. Progress lives in [store] so it survives the
 * process being killed between parts; thread-safe.
 */
internal class PartTracker(private val store: PartProgressStore = InMemoryPartProgressStore()) {

    @Synchronized
    fun report(messageId: Long, partCount: Int, success: Boolean): SendOutcome {
        if (partCount <= 1) return if (success) SendOutcome.Sent else SendOutcome.Failed
        val before = store.load(messageId) ?: PartProgress(0, false)
        val state = PartProgress(before.reported + 1, before.failed || !success)
        val done = state.reported >= partCount
        if (done) store.remove(messageId) else store.save(messageId, state)
        return when {
            !success -> SendOutcome.Failed
            state.failed -> SendOutcome.Pending
            done -> SendOutcome.Sent
            else -> SendOutcome.Pending
        }
    }
}
