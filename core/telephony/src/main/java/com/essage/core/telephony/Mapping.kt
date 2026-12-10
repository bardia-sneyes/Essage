package com.essage.core.telephony

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/*
 * Pure mapping helpers (no Android types) so they can be unit tested on the JVM.
 */

internal fun smsDirection(type: Int): Direction =
    if (type == SmsType.INBOX) Direction.Incoming else Direction.Outgoing

internal fun smsMessageStatus(type: Int, status: Int): MessageStatus = when (type) {
    SmsType.INBOX -> MessageStatus.Received
    // A sent text stays "Sent" while its delivery report is pending; a failed report shows as Failed.
    SmsType.SENT -> when (status) {
        SmsStatus.COMPLETE -> MessageStatus.Delivered
        SmsStatus.FAILED -> MessageStatus.Failed
        else -> MessageStatus.Sent
    }
    SmsType.OUTBOX -> MessageStatus.Sending
    // Held back until the phone has service again (see Outbox).
    SmsType.QUEUED -> MessageStatus.Waiting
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

/** One row of the MMS address table. */
internal class MmsAddrRow(val messageId: Long, val type: Int, val address: String?)

/**
 * The address each message shows: the sender of an incoming MMS, the first recipient of an
 * outgoing one. [rows] are in provider order; messages without a usable address are left out.
 */
internal fun mmsAddressesByMessage(rows: List<MmsAddrRow>, directions: Map<Long, Direction>): Map<Long, String> {
    val result = HashMap<Long, String>()
    for (row in rows) {
        val direction = directions[row.messageId] ?: continue
        val wanted = if (direction == Direction.Incoming) MmsAddrColumns.TYPE_FROM else MmsAddrColumns.TYPE_TO
        val address = row.address
        if (row.type != wanted || address.isNullOrEmpty() || address == MmsAddrColumns.INSERT_ADDRESS_TOKEN) continue
        result.putIfAbsent(row.messageId, address)
    }
    return result
}

/** `?,?,?` for [count] bound values of an IN clause. */
internal fun sqlPlaceholders(count: Int): String = List(count) { "?" }.joinToString(",")

/** The mime type of a Content-Type value, without parameters: `text/plain; charset=x` gives `text/plain`. */
internal fun mimeTypeOf(contentType: String?): String =
    contentType.orEmpty().substringBefore(';').trim().lowercase()

/** The value of parameter [name] of a Content-Type value, unquoted, or null. */
internal fun contentTypeParameter(contentType: String?, name: String): String? =
    contentType.orEmpty().split(';').drop(1).firstNotNullOfOrNull { part ->
        val key = part.substringBefore('=').trim()
        if (key.equals(name, ignoreCase = true) && '=' in part) part.substringAfter('=').trim().trim('"').ifEmpty { null } else null
    }

private const val MIB_UTF_16LE = 1014
private const val MIB_WINDOWS_1252 = 2252
private const val MIB_WINDOWS_1256 = 2256

private val windows1256: Charset? = runCatching { Charset.forName("windows-1256") }.getOrNull()
private val windows1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

/** The charset for an IANA MIBenum number as MMS stores it (`chset`), or null when unknown. */
internal fun charsetForMibEnum(id: Int): Charset? = when (id) {
    MmsTokens.UTF_8 -> Charsets.UTF_8
    MmsTokens.ISO_8859_1 -> Charsets.ISO_8859_1
    MmsTokens.US_ASCII -> Charsets.US_ASCII
    MmsTokens.UTF_16 -> Charsets.UTF_16
    MmsTokens.UTF_16BE -> Charsets.UTF_16BE
    MIB_UTF_16LE -> Charsets.UTF_16LE
    MIB_WINDOWS_1252 -> windows1252
    MIB_WINDOWS_1256 -> windows1256
    else -> null
}

private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
    charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
} catch (e: CharacterCodingException) {
    null
}

/**
 * Text of a text part: in the part's own charset ([charsetId] is the `chset` column, [headerCharset]
 * a `charset=` parameter of its content type) when the bytes are valid in it, else UTF-8, else
 * windows-1256 (Persian and Arabic phones), else windows-1252.
 */
internal fun decodePartText(bytes: ByteArray, charsetId: Int = 0, headerCharset: String? = null): String {
    val declared = charsetForMibEnum(charsetId)
        ?: headerCharset?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }
    val text = declared?.let { decodeStrict(bytes, it) }
        ?: decodeStrict(bytes, Charsets.UTF_8)
        ?: windows1256?.let { decodeStrict(bytes, it) }
        ?: String(bytes, windows1252)
    return text.removePrefix("\uFEFF")
}

private const val RETRY_BASE_MILLIS = 1_000L
private const val RETRY_MAX_MILLIS = 30_000L

/** Wait before retry number [attempt] (0-based) of a failed provider read: 1 s, 2 s, 4 s ... up to 30 s. */
internal fun retryDelayMillis(attempt: Long): Long =
    (RETRY_BASE_MILLIS shl attempt.coerceIn(0L, 5L).toInt()).coerceAtMost(RETRY_MAX_MILLIS)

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
internal enum class SendOutcome {
    Pending,
    Sent,
    Failed,

    /** No part went out because the phone had no service: the message can wait and go again later. */
    NoService,
}

/** What the radio said about one part. */
internal enum class PartResult { Ok, NoService, Failed }

/**
 * Part results reported so far for one multipart message: how many reported, whether one failed
 * outright, and how many went out.
 */
internal data class PartProgress(val reported: Int, val failed: Boolean, val sent: Int = 0)

/** Where [PartTracker] keeps progress. Must be thread-safe or used under the tracker's lock. */
internal interface PartProgressStore {
    fun load(messageId: Long): PartProgress?
    fun save(messageId: Long, progress: PartProgress)
    fun remove(messageId: Long)
    fun ids(): Set<Long>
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
    override fun ids(): Set<Long> = states.keys.toSet()
}

/**
 * Tracks send results of multipart messages: a message is sent once every part reported
 * success, and failed as soon as any part fails outright. Parts refused for lack of service wait
 * for the rest: only when none went out at all can the message safely go again later
 * ([SendOutcome.NoService]); if some did, it is failed. Progress lives in [store] so it survives
 * the process being killed between parts; thread-safe.
 */
internal class PartTracker(private val store: PartProgressStore = InMemoryPartProgressStore()) {

    @Synchronized
    fun report(messageId: Long, partCount: Int, result: PartResult): SendOutcome {
        if (partCount <= 1) {
            return when (result) {
                PartResult.Ok -> SendOutcome.Sent
                PartResult.NoService -> SendOutcome.NoService
                PartResult.Failed -> SendOutcome.Failed
            }
        }
        val before = store.load(messageId) ?: PartProgress(0, false)
        val state = PartProgress(
            reported = before.reported + 1,
            failed = before.failed || result == PartResult.Failed,
            sent = before.sent + if (result == PartResult.Ok) 1 else 0,
        )
        val done = state.reported >= partCount
        if (done) store.remove(messageId) else store.save(messageId, state)
        return when {
            result == PartResult.Failed -> SendOutcome.Failed
            // Already written as failed by the part that failed.
            state.failed -> SendOutcome.Pending
            !done -> SendOutcome.Pending
            state.sent >= partCount -> SendOutcome.Sent
            state.sent == 0 -> SendOutcome.NoService
            // Some parts went out and some found no service: sending again would repeat them.
            else -> SendOutcome.Failed
        }
    }

    /** Forgets [messageId]: it was cancelled, timed out or is about to go again. */
    @Synchronized
    fun forget(messageId: Long) = store.remove(messageId)

    /** Drops progress of every message not in [keep] (results that will never come). */
    @Synchronized
    fun retainOnly(keep: Set<Long>) {
        store.ids().filterNot { it in keep }.forEach(store::remove)
    }
}
