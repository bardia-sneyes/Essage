package com.essage.core.intelligence

/** What kind of address sent a message. Derived from the raw address string. */
enum class SenderKind {
    /** No address known. */
    Unknown,

    /** A regular phone number (a person, or a business texting from a long number). */
    Phone,

    /** A short code or bulk/service number (e.g. `72975`, Iranian `3000…`/`2000…` panels). */
    ShortCode,

    /** An alphanumeric sender id such as `AMAZON`, `VM-HDFCBK`, `BankMellat`. */
    Alphanumeric,

    /** An e-mail address (email-to-SMS gateways). */
    Email;

    /** Short codes and alphanumeric ids are almost always automated services. */
    val isAutomated: Boolean get() = this == ShortCode || this == Alphanumeric

    companion object {
        /** Bulk SMS panel prefixes used by Iranian services (after the `98` country code). */
        private val SERVICE_PREFIXES = listOf("1000", "2000", "3000", "5000", "9000", "021000")

        /**
         * @param body the message text, when known. A bare number starting `98` is only taken for an
         * Iranian service panel when the text is Persian/Arabic; without a body it always is.
         */
        fun of(address: String?, body: String? = null): SenderKind {
            if (address.isNullOrBlank()) return Unknown
            val a = TextNormalizer.toAsciiDigits(address.trim())
            if ('@' in a) return Email
            if (a.any { it.isLetter() }) return Alphanumeric
            val digits = a.filter { it in '0'..'9' }
            if (digits.isEmpty()) return Unknown
            if (digits.length <= 6) return ShortCode
            val national = when {
                digits.startsWith("0098") -> digits.substring(4)
                digits.startsWith("98") && digits.length > 9 && !a.startsWith("0") -> digits.substring(2)
                else -> digits
            }
            if (SERVICE_PREFIXES.any { national.startsWith(it) || digits.startsWith(it) }) return ShortCode
            // Iranian bank/service numbers such as 98700717 / 9830001 / 98100xx are short too.
            // A bare local number elsewhere can start with 98 too, so an Iranian text is required
            // unless the address says `+98`.
            val iranianContext = a.startsWith("+") || body == null || body.any { it in '\u0600'..'\u06FF' }
            if (digits.startsWith("98") && digits.length <= 9 && iranianContext) return ShortCode
            return Phone
        }
    }
}

/**
 * One message as the intelligence rules see it.
 *
 * @param body the text as received.
 * @param sender raw sender address (phone number, short code or alphanumeric id); null if unknown.
 * @param senderIsContact true when the address resolves to a saved contact.
 * @param isIncoming false for messages the user sent.
 * @param timestampMillis when it was sent/received; used only for ordering and recency.
 * @param spamRules false skips the scam scoring (the sender is on the user's "not spam" list).
 * @param history what the caller knows about the sender's past in the thread, for [AdsFilter];
 *  null when it doesn't know.
 */
data class MessageInput(
    val body: String,
    val sender: String? = null,
    val senderIsContact: Boolean = false,
    val isIncoming: Boolean = true,
    val timestampMillis: Long = 0L,
    val spamRules: Boolean = true,
    val history: SenderHistory? = null,
) {
    val senderKind: SenderKind = SenderKind.of(sender, body)
    val senderIsAlphanumeric: Boolean get() = senderKind == SenderKind.Alphanumeric
    val senderIsShortCode: Boolean get() = senderKind == SenderKind.ShortCode
}
