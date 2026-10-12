package com.essage.core.mms

/** Thrown by [MmsPdu.parse] for malformed, truncated or unsupported PDUs. */
class MmsParseException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** X-Mms-MMS-Version values (major in the high nibble, minor in the low nibble). */
object MmsVersion {
    const val V1_0 = 0x10
    const val V1_1 = 0x11
    const val V1_2 = 0x12
    const val V1_3 = 0x13
}

/** X-Mms-Message-Type values. */
object MessageType {
    const val SEND_REQ = 0x80
    const val SEND_CONF = 0x81
    const val NOTIFICATION_IND = 0x82
    const val NOTIFYRESP_IND = 0x83
    const val RETRIEVE_CONF = 0x84
    const val ACKNOWLEDGE_IND = 0x85
    const val DELIVERY_IND = 0x86
    const val READ_REC_IND = 0x87
    const val READ_ORIG_IND = 0x88
}

/** X-Mms-Status values (M-NotifyResp.ind and M-Delivery.ind). */
object MmsStatus {
    const val EXPIRED = 0x80
    const val RETRIEVED = 0x81
    const val REJECTED = 0x82
    const val DEFERRED = 0x83
    const val UNRECOGNISED = 0x84
    const val INDETERMINATE = 0x85
    const val FORWARDED = 0x86
    const val UNREACHABLE = 0x87
}

/** X-Mms-Response-Status values (M-Send.conf). */
object ResponseStatus {
    const val OK = 0x80

    // MMS 1.0 style (obsolete but still seen in the wild).
    const val ERROR_UNSPECIFIED = 0x81
    const val ERROR_SERVICE_DENIED = 0x82
    const val ERROR_MESSAGE_FORMAT_CORRUPT = 0x83
    const val ERROR_SENDING_ADDRESS_UNRESOLVED = 0x84
    const val ERROR_MESSAGE_NOT_FOUND = 0x85
    const val ERROR_NETWORK_PROBLEM = 0x86
    const val ERROR_CONTENT_NOT_ACCEPTED = 0x87
    const val ERROR_UNSUPPORTED_MESSAGE = 0x88

    // Transient failures (0xC0..0xDF).
    const val ERROR_TRANSIENT_FAILURE = 0xC0
    const val ERROR_TRANSIENT_SENDING_ADDRESS_UNRESOLVED = 0xC1
    const val ERROR_TRANSIENT_MESSAGE_NOT_FOUND = 0xC2
    const val ERROR_TRANSIENT_NETWORK_PROBLEM = 0xC3
    const val ERROR_TRANSIENT_PARTIAL_SUCCESS = 0xC4

    // Permanent failures (0xE0..0xFF).
    const val ERROR_PERMANENT_FAILURE = 0xE0
    const val ERROR_PERMANENT_SERVICE_DENIED = 0xE1
    const val ERROR_PERMANENT_MESSAGE_FORMAT_CORRUPT = 0xE2
    const val ERROR_PERMANENT_SENDING_ADDRESS_UNRESOLVED = 0xE3
    const val ERROR_PERMANENT_MESSAGE_NOT_FOUND = 0xE4
    const val ERROR_PERMANENT_CONTENT_NOT_ACCEPTED = 0xE5
    const val ERROR_PERMANENT_REPLY_CHARGING_LIMITATIONS_NOT_MET = 0xE6
    const val ERROR_PERMANENT_REPLY_CHARGING_REQUEST_NOT_ACCEPTED = 0xE7
    const val ERROR_PERMANENT_REPLY_CHARGING_FORWARDING_DENIED = 0xE8
    const val ERROR_PERMANENT_REPLY_CHARGING_NOT_SUPPORTED = 0xE9
    const val ERROR_PERMANENT_ADDRESS_HIDING_NOT_SUPPORTED = 0xEA
    const val ERROR_PERMANENT_LACK_OF_PREPAID = 0xEB

    fun isOk(v: Int): Boolean = v == OK

    /** True for failures worth retrying (transient range, or the legacy network-problem code). */
    fun isTransient(v: Int): Boolean = v in 0xC0..0xDF || v == ERROR_NETWORK_PROBLEM

    fun isPermanent(v: Int): Boolean = !isOk(v) && !isTransient(v)
}

/** X-Mms-Retrieve-Status values (M-Retrieve.conf). */
object RetrieveStatus {
    const val OK = 0x80
    const val ERROR_TRANSIENT_FAILURE = 0xC0
    const val ERROR_TRANSIENT_MESSAGE_NOT_FOUND = 0xC1
    const val ERROR_TRANSIENT_NETWORK_PROBLEM = 0xC2
    const val ERROR_PERMANENT_FAILURE = 0xE0
    const val ERROR_PERMANENT_SERVICE_DENIED = 0xE1
    const val ERROR_PERMANENT_MESSAGE_NOT_FOUND = 0xE2
    const val ERROR_PERMANENT_CONTENT_UNSUPPORTED = 0xE3

    fun isOk(v: Int): Boolean = v == OK
}

/** X-Mms-Read-Status values. */
object ReadStatus {
    const val READ = 0x80
    const val DELETED_WITHOUT_READ = 0x81
}

/** Header field assigned numbers (without the 0x80 bit) from OMA-TS-MMS-ENC. */
internal object HeaderField {
    const val BCC = 0x01
    const val CC = 0x02
    const val CONTENT_LOCATION = 0x03
    const val CONTENT_TYPE = 0x04
    const val DATE = 0x05
    const val DELIVERY_REPORT = 0x06
    const val DELIVERY_TIME = 0x07
    const val EXPIRY = 0x08
    const val FROM = 0x09
    const val MESSAGE_CLASS = 0x0A
    const val MESSAGE_ID = 0x0B
    const val MESSAGE_TYPE = 0x0C
    const val MMS_VERSION = 0x0D
    const val MESSAGE_SIZE = 0x0E
    const val PRIORITY = 0x0F
    const val READ_REPORT = 0x10
    const val REPORT_ALLOWED = 0x11
    const val RESPONSE_STATUS = 0x12
    const val RESPONSE_TEXT = 0x13
    const val SENDER_VISIBILITY = 0x14
    const val STATUS = 0x15
    const val SUBJECT = 0x16
    const val TO = 0x17
    const val TRANSACTION_ID = 0x18
    const val RETRIEVE_STATUS = 0x19
    const val RETRIEVE_TEXT = 0x1A
    const val READ_STATUS = 0x1B
}

/** Well-known token values shared by several headers. */
internal object Token {
    const val YES = 0x80
    const val NO = 0x81
    const val ADDRESS_PRESENT = 0x80
    const val INSERT_ADDRESS = 0x81
    const val ABSOLUTE = 0x80
    const val RELATIVE = 0x81
}
