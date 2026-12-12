package com.essage.core.intelligence

/**
 * Telling an advertiser to stop. Iranian bulk lines must end an ad with "لغو11": text 11 back and the
 * line sends this number no more ads.
 */
object StopAds {
    /** What the advertiser's line takes as "stop". */
    const val REPLY = "11"

    /** The dialling code where every Iranian operator lets its customers turn off all bulk ads. */
    const val OPERATOR_CODE = "*800#"

    /** "لغو11", "لغو 11", "لغو: 11"; not "لغو 111". */
    private val FOOTER = Regex("لغو\\s*[:=]?\\s*11(?![0-9])")

    /**
     * Number ranges of bulk lines that look like mobile numbers (the virtual operators sell both).
     * Ordinary mobile numbers are never answered: that would tell a stranger the number is in use.
     */
    private val BULK_MOBILE = listOf("998", "999")

    fun hasFooter(body: String): Boolean = FOOTER.containsMatchIn(TextNormalizer.normalize(body))

    /**
     * Whether texting [REPLY] to [sender] can stop its ads: a bulk line (a name can't be answered),
     * and [body], one of its texts, says so. Never for a text the scam rules catch, as a reply only
     * tells a scammer that someone reads them. The caller leaves out saved contacts.
     */
    fun canReply(sender: String, body: String, rules: Categorizer): Boolean {
        if (!hasFooter(body)) return false
        val bulk = when (SenderKind.of(sender, body)) {
            SenderKind.ShortCode -> true
            SenderKind.Phone -> national(sender).let { n -> BULK_MOBILE.any { n.startsWith(it) } }
            else -> false
        }
        return bulk && rules.categorize(MessageInput(body, sender)).category != MessageCategory.Spam
    }

    /** Whether the user's own text [body] is only such a reply, so no sign that they talk to the sender. */
    fun isReply(body: String): Boolean = TextNormalizer.toAsciiDigits(body.trim()) == REPLY

    private fun national(sender: String): String {
        val digits = TextNormalizer.toAsciiDigits(sender).filter { it in '0'..'9' }
        return when {
            digits.startsWith("0098") -> digits.drop(4)
            digits.startsWith("98") && digits.length == 12 -> digits.drop(2)
            else -> digits.removePrefix("0")
        }
    }
}
