package com.essage.core.mms

/** Any MMS PDU understood by [MmsPdu]. */
sealed interface Pdu

/** One body part of a multipart MMS. */
data class MmsPart(
    /** Lower-cased media type, e.g. "image/jpeg", "text/plain", "application/smil". */
    val contentType: String,
    val data: ByteArray,
    /** IANA MIBenum, e.g. 106 = UTF-8. */
    val charset: Int? = null,
    val name: String? = null,
    val fileName: String? = null,
    /** Without angle brackets; the encoder adds `<...>`. */
    val contentId: String? = null,
    val contentLocation: String? = null,
) {
    /** Decoded text for `text/` parts using [charset] (UTF-8 when absent or unknown), else null. */
    fun text(): String? {
        if (!contentType.trim().startsWith("text/", ignoreCase = true)) return null
        val cs = charset?.let { MibCharsets.forMib(it) } ?: kotlin.text.Charsets.UTF_8
        return String(data, cs)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MmsPart) return false
        return contentType == other.contentType &&
            data.contentEquals(other.data) &&
            charset == other.charset &&
            name == other.name &&
            fileName == other.fileName &&
            contentId == other.contentId &&
            contentLocation == other.contentLocation
    }

    override fun hashCode(): Int {
        var result = contentType.hashCode()
        result = 31 * result + data.contentHashCode()
        result = 31 * result + (charset ?: 0)
        result = 31 * result + (name?.hashCode() ?: 0)
        result = 31 * result + (fileName?.hashCode() ?: 0)
        result = 31 * result + (contentId?.hashCode() ?: 0)
        result = 31 * result + (contentLocation?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "MmsPart(contentType=$contentType, data=${data.size} bytes, charset=$charset, name=$name, " +
            "fileName=$fileName, contentId=$contentId, contentLocation=$contentLocation)"
}

/** M-Notification.ind (0x82): the MMSC tells us a message is waiting at [contentLocation]. */
data class NotificationInd(
    val transactionId: String,
    val mmsVersion: Int,
    /** Normalized sender address (no `/TYPE=PLMN`), or null when hidden. */
    val from: String?,
    val subject: String?,
    val messageClass: String?,
    val messageSize: Long,
    /** Raw X-Mms-Expiry value: seconds since epoch if [expiryAbsolute], else seconds from now. */
    val expirySeconds: Long?,
    val contentLocation: String,
    val expiryAbsolute: Boolean = false,
) : Pdu

/** M-Retrieve.conf (0x84): the downloaded message. */
data class RetrieveConf(
    val transactionId: String?,
    val mmsVersion: Int,
    val messageId: String?,
    val dateSeconds: Long?,
    val from: String?,
    val to: List<String>,
    val cc: List<String>,
    val subject: String?,
    /** Lower-cased top-level media type, e.g. "application/vnd.wap.multipart.related". */
    val contentType: String,
    val retrieveStatus: Int?,
    val parts: List<MmsPart>,
    /** True when the body was damaged (truncated, bad lengths, unreadable part) and [parts] holds only what survived. */
    val partial: Boolean = false,
) : Pdu

/**
 * M-Send.req (0x80). From is always encoded as insert-address-token. The body is
 * multipart/related (type + start pointing at the SMIL part, which is moved first) when a
 * SMIL part exists, else multipart/mixed. [expirySeconds] is encoded as a relative expiry.
 */
data class SendReq(
    val transactionId: String,
    val to: List<String>,
    val cc: List<String> = emptyList(),
    val bcc: List<String> = emptyList(),
    val subject: String? = null,
    val dateSeconds: Long? = null,
    val messageClass: String = "personal",
    val expirySeconds: Long? = null,
    val deliveryReport: Boolean = false,
    val readReport: Boolean = false,
    val parts: List<MmsPart>,
    val mmsVersion: Int = MmsVersion.V1_2,
) : Pdu

/** M-Send.conf (0x81). */
data class SendConf(
    val transactionId: String?,
    val responseStatus: Int,
    val responseText: String?,
    val messageId: String?,
) : Pdu

/** M-NotifyResp.ind (0x83). [status] is one of [MmsStatus]. */
data class NotifyRespInd(
    val transactionId: String,
    val status: Int,
    val reportAllowed: Boolean = true,
    val mmsVersion: Int = MmsVersion.V1_2,
) : Pdu

/** M-Acknowledge.ind (0x85). */
data class AcknowledgeInd(
    val transactionId: String,
    val reportAllowed: Boolean = true,
    val mmsVersion: Int = MmsVersion.V1_2,
) : Pdu

/** M-Delivery.ind (0x86). [status] is one of [MmsStatus]. */
data class DeliveryInd(
    val messageId: String?,
    val to: List<String>,
    val dateSeconds: Long?,
    val status: Int,
) : Pdu

/** M-Read-Orig.ind (0x88). [readStatus] is one of [ReadStatus]. */
data class ReadOrigInd(
    val messageId: String?,
    val from: String?,
    val to: List<String>,
    val dateSeconds: Long?,
    val readStatus: Int,
) : Pdu

/** M-Read-Rec.ind (0x87). From is encoded as insert-address-token. */
data class ReadRecInd(
    val messageId: String,
    val to: List<String>,
    val readStatus: Int,
    val dateSeconds: Long? = null,
    val mmsVersion: Int = MmsVersion.V1_2,
) : Pdu
