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
    const val ID = "_id"
    const val THREAD_ID = "thread_id"
    const val DATE = "date"
    const val MESSAGE_BOX = "msg_box"
    const val READ = "read"
    const val SEEN = "seen"
    const val SUBSCRIPTION_ID = "sub_id"
    const val SUBJECT = "sub"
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
    const val TEXT_PLAIN = "text/plain"
}

internal object MmsAddrColumns {
    const val ADDRESS = "address"
    const val TYPE = "type"

    /** PduHeaders.FROM */
    const val TYPE_FROM = 137

    /** PduHeaders.TO */
    const val TYPE_TO = 151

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

    fun mmsAddr(messageId: Long) = "content://mms/$messageId/addr"

    fun mmsPart(partId: Long) = "content://mms/part/$partId"
}
