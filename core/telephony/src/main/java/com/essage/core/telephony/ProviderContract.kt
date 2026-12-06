package com.essage.core.telephony

/*
 * Column names and enum values of the Telephony provider, mirrored as plain constants so the
 * pure mapping code stays free of Android types (and JVM-testable). Values match
 * android.provider.Telephony.
 */

internal object SmsColumns {
    const val ID = "_id"
    const val THREAD_ID = "thread_id"
    const val ADDRESS = "address"
    const val BODY = "body"
    const val DATE = "date"
    const val DATE_SENT = "date_sent"
    const val TYPE = "type"
    const val STATUS = "status"
    const val READ = "read"
    const val SEEN = "seen"
    const val SUBSCRIPTION_ID = "sub_id"
    const val PROTOCOL = "protocol"
    const val SERVICE_CENTER = "service_center"
    const val REPLY_PATH_PRESENT = "reply_path_present"
    const val LOCKED = "locked"
}

internal object SmsType {
    const val INBOX = 1
    const val SENT = 2
    const val DRAFT = 3
    const val OUTBOX = 4
    const val FAILED = 5
    const val QUEUED = 6
}

internal object SmsStatus {
    const val NONE = -1
    const val COMPLETE = 0
    const val PENDING = 32
    const val FAILED = 64
}

internal object MmsColumns {
    const val LOCKED = "locked"
    const val ID = "_id"
    const val THREAD_ID = "thread_id"
    const val DATE = "date"
    const val MESSAGE_BOX = "msg_box"
    const val READ = "read"
    const val SEEN = "seen"
    const val SUBSCRIPTION_ID = "sub_id"
    const val SUBJECT = "sub"
    const val SUBJECT_CHARSET = "sub_cs"
    const val DATE_SENT = "date_sent"
    const val MESSAGE_TYPE = "m_type"
    const val MMS_VERSION = "v"
    const val MESSAGE_ID = "m_id"
    const val CONTENT_TYPE = "ct_t"
    const val CONTENT_LOCATION = "ct_l"
    const val TRANSACTION_ID = "tr_id"
    const val MESSAGE_SIZE = "m_size"
    const val MESSAGE_CLASS = "m_cls"
    const val EXPIRY = "exp"
    const val PRIORITY = "pri"
    const val DELIVERY_REPORT = "d_rpt"
    const val READ_REPORT = "rr"
    const val RESPONSE_STATUS = "resp_st"
    const val STATUS = "st"
    const val TEXT_ONLY = "text_only"
}

/** X-Mms-Message-Type values stored in `m_type`. */
internal object MmsMessageType {
    const val SEND_REQ = 0x80
    const val NOTIFICATION_IND = 0x82
    const val RETRIEVE_CONF = 0x84
}

/** Yes/no and priority tokens as the provider stores them. */
internal object MmsTokens {
    const val YES = 0x80
    const val NO = 0x81
    const val PRIORITY_NORMAL = 0x81
    const val UTF_8 = 106
    const val ISO_8859_1 = 4
    const val US_ASCII = 3
    const val UTF_16 = 1015
    const val UTF_16BE = 1013

    /** X-Mms-Status "retrieved": what a delivery report says once the recipient has it. */
    const val STATUS_RETRIEVED = 0x81
}

internal object MmsBox {
    const val INBOX = 1
    const val SENT = 2
    const val DRAFTS = 3
    const val OUTBOX = 4
    const val FAILED = 5
}

internal object MmsPartColumns {
    const val ID = "_id"
    const val MESSAGE_ID = "mid"
    const val CONTENT_TYPE = "ct"
    const val TEXT = "text"
    const val DATA = "_data"
    const val CHARSET = "chset"
    const val CONTENT_ID = "cid"
    const val CONTENT_LOCATION = "cl"
    const val NAME = "name"
    const val FILE_NAME = "fn"
    const val TEXT_PLAIN = "text/plain"
    const val SMIL = "application/smil"
}

internal object MmsAddrColumns {
    const val ADDRESS = "address"
    const val TYPE = "type"

    /** PduHeaders.FROM */
    const val TYPE_FROM = 137

    /** PduHeaders.TO */
    const val TYPE_TO = 151

    /** PduHeaders.CC */
    const val TYPE_CC = 130

    const val CHARSET = "charset"

    /** Id of the message the address belongs to, in the table of all addresses. */
    const val MESSAGE_ID = "msg_id"

    /** Placeholder the framework stores as the "from" of our own outgoing MMS. */
    const val INSERT_ADDRESS_TOKEN = "insert-address-token"
}

internal object ThreadColumns {
    const val ID = "_id"
    const val DATE = "date"
    const val MESSAGE_COUNT = "message_count"
    const val RECIPIENT_IDS = "recipient_ids"
    const val SNIPPET = "snippet"
    const val READ = "read"
}

internal object CanonicalAddressColumns {
    const val ID = "_id"
    const val ADDRESS = "address"
}

internal object PhoneLookupColumns {
    const val DISPLAY_NAME = "display_name"
    const val PHOTO_THUMBNAIL_URI = "photo_thumb_uri"
}

internal object ProviderUris {
    const val MMS_SMS = "content://mms-sms/"
    const val CANONICAL_ADDRESSES = "content://mms-sms/canonical-addresses"
    const val SMS = "content://sms"
    const val MMS = "content://mms"
    const val MMS_PART = "content://mms/part"

    /** The address table of all messages; filter on [MmsAddrColumns.MESSAGE_ID]. */
    const val MMS_ADDR = "content://mms/addr"

    fun mmsAddr(messageId: Long) = "content://mms/$messageId/addr"

    fun mmsPart(partId: Long) = "content://mms/part/$partId"

    fun mmsParts(messageId: Long) = "content://mms/$messageId/part"

    fun mmsMessage(messageId: Long) = "content://mms/$messageId"
}

/** The WHERE clause of a bulk clean-up; ids are numbers, so they are written inline. Pure. */
internal object CleanupSelection {
    fun build(
        dateColumn: String,
        cutoff: Long,
        lockedColumn: String,
        idColumn: String,
        threadColumn: String,
        onlyThreads: Collection<Long>?,
        keepThreads: Collection<Long>,
        keepIds: Collection<Long>,
        extra: String? = null,
    ): String = buildString {
        append(dateColumn).append(" < ").append(cutoff)
        append(" AND ").append(lockedColumn).append(" = 0")
        if (extra != null) append(" AND (").append(extra).append(')')
        if (onlyThreads != null) append(" AND ").append(threadColumn).append(" IN (").append(onlyThreads.joinToString(",")).append(')')
        if (keepThreads.isNotEmpty()) append(" AND ").append(threadColumn).append(" NOT IN (").append(keepThreads.joinToString(",")).append(')')
        if (keepIds.isNotEmpty()) append(" AND ").append(idColumn).append(" NOT IN (").append(keepIds.joinToString(",")).append(')')
    }
}
