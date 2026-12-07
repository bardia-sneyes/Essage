package com.essage.core.intelligence

import com.essage.core.otp.OtpDetector

/** What the user's own spam lists say about one message. */
enum class SpamDecision {
    /** On the spam numbers list, or a listed word with no exemption. */
    Spam,

    /** On the "not spam" allow list: never spam, whatever the rules think. */
    NotSpam,

    /** The lists have no say; the scoring rules decide. */
    Rules,
}

/**
 * @param reasons machine-readable tags such as `"number-list:+98990*"`, `"word-list:you have won"`,
 *  `"allow-list:BANK"`, `"exempt:otp"`.
 */
data class SpamVerdict(val decision: SpamDecision, val reasons: List<String> = emptyList()) {
    val isSpam: Boolean get() = decision == SpamDecision.Spam
}

/**
 * How the user wants the spam lists applied (Settings > Spam filters).
 *
 * @param hideEachMessage judge every message on its own: an incoming text with a listed word is
 *  hidden from its conversation and never notifies ([SpamFilter.hides]), while the thread itself
 *  stays where it was. Off: a listed word in a thread's latest text sends the whole thread to Spam.
 * @param checkContacts saved contacts are checked too (listed words and the scam scoring). Off,
 *  only the spam numbers list applies to them.
 * @param ads which ads [AdsJudge] hides, message by message, whatever [hideEachMessage] says.
 */
data class SpamOptions(
    val hideEachMessage: Boolean = false,
    val checkContacts: Boolean = false,
    val ads: AdsFilter = AdsFilter.Off,
)

/**
 * The user's on-device spam lists, compiled for matching. Immutable and thread-safe; build a new
 * one when a list changes.
 *
 * Decision order ([judge]):
 * 1. Sender on the allow list: [SpamDecision.NotSpam] (beats every rule and both lists).
 * 2. Sender on the spam numbers list (exact or prefix): [SpamDecision.Spam]. This is the user's
 *    explicit word, so it applies to contacts and one-time codes too.
 * 3. A spam word or phrase in the text: [SpamDecision.Spam], unless the message is a one-time
 *    code, or the sender is a saved contact and [SpamOptions.checkContacts] is off.
 * 4. An ad that [SpamOptions.ads] hides ([AdsJudge]): [SpamDecision.Spam], reason `ads:…`.
 * 5. Otherwise [SpamDecision.Rules].
 *
 * Words match case-insensitively on whole words or phrases after [TextNormalizer.normalize]
 * (Persian/Arabic letter variants, digits, ZWNJ) with diacritics and tatweel removed. A listed
 * phrase is trimmed, and between its words any run of whitespace (spaces, tabs, line breaks,
 * no-break and other Unicode spaces, ZWNJ) or none at all matches: "gift card" also catches
 * "gift   card", "gift\ncard" and "giftcard".
 */
class SpamFilter private constructor(
    private val shared: Compiled,
    val spamSenders: List<SenderPattern>,
    val allowedSenders: List<SenderPattern>,
    val options: SpamOptions,
    /** What this phone learned from its owner's "Spam" and "Not spam". */
    val personal: PersonalLayer,
    /** The ad model, read on first use (it is a resource of a few hundred KB). */
    private val model: () -> PurposeModel?,
) {
    constructor(
        words: Collection<String> = emptyList(),
        spamSenders: List<SenderPattern> = emptyList(),
        allowedSenders: List<SenderPattern> = emptyList(),
        options: SpamOptions = SpamOptions(),
        personal: PersonalLayer = PersonalLayer.EMPTY,
        model: () -> PurposeModel? = { PurposeModel.bundled },
    ) : this(Compiled(words, spamSenders, allowedSenders), spamSenders, allowedSenders, options, personal, model)

    /** What building a filter costs (regexes, sender lookups); shared by [withOptions] copies. */
    private class Compiled(words: Collection<String>, spam: List<SenderPattern>, allowed: List<SenderPattern>) {
        val words: List<Pair<String, Regex>> = words.asSequence()
            .map { it.trim() }
            .filter { normalizeWord(it).isNotEmpty() }
            .distinctBy { normalizeWord(it) }
            .map { it to wordRegex(it) }
            .toList()
        val spamIndex = SenderIndex(spam)
        val allowIndex = SenderIndex(allowed)
    }

    private val compiled: List<Pair<String, Regex>> get() = shared.words

    val words: List<String> get() = compiled.map { it.first }

    val isEmpty: Boolean get() = compiled.isEmpty() && spamSenders.isEmpty() && allowedSenders.isEmpty()

    fun allowedEntry(sender: String?): SenderPattern? = shared.allowIndex.first(sender)

    fun listedEntry(sender: String?): SenderPattern? = shared.spamIndex.first(sender)

    /** Listed words found in [body], in list order. */
    fun matchedWords(body: String): List<String> {
        if (compiled.isEmpty() || body.isBlank()) return emptyList()
        val text = normalizeText(body)
        return compiled.filter { (_, regex) -> regex.containsMatchIn(text) }.map { it.first }
    }

    /** The lists' verdict on [input]; see the class docs for the order. */
    fun judge(input: MessageInput): SpamVerdict {
        if (!input.isIncoming) return SpamVerdict(SpamDecision.Rules)
        val sender = input.sender?.takeIf { it.isNotBlank() }?.let { Address.of(it) }
        shared.allowIndex.firstFor(sender)?.let { return SpamVerdict(SpamDecision.NotSpam, listOf("allow-list:${it.label}")) }
        shared.spamIndex.firstFor(sender)?.let { return SpamVerdict(SpamDecision.Spam, listOf("number-list:${it.label}")) }
        val matched = matchedWords(input.body)
        if (matched.isEmpty()) {
            val ad = AdsJudge.hides(input, options.ads, if (options.ads == AdsFilter.Off) null else model(), personal)
            return if (ad != null) SpamVerdict(SpamDecision.Spam, listOf(ad)) else SpamVerdict(SpamDecision.Rules)
        }
        if (input.senderIsContact && !options.checkContacts) return SpamVerdict(SpamDecision.Rules, listOf("exempt:contact"))
        val otp = OtpDetector.detect(input.body, input.sender)
        if (otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD) {
            return SpamVerdict(SpamDecision.Rules, listOf("exempt:otp"))
        }
        return SpamVerdict(SpamDecision.Spam, matched.map { "word-list:$it" })
    }

    /** Whether [hides] can say yes at all; when false, callers can skip judging message by message. */
    val hidesAnything: Boolean get() = (options.hideEachMessage && compiled.isNotEmpty()) || options.ads != AdsFilter.Off

    /**
     * What [MessageInput.history] should say for a thread: [replied] when the user has written in
     * it, and whether any of [incoming] (the sender's recent texts) is a code, a payment, a bill or
     * a delivery, which makes the sender a service the user uses. The second part is only worked
     * out when [AdsFilter.Balanced] needs it.
     */
    fun history(replied: Boolean, incoming: List<String>, sender: String?): SenderHistory {
        if (replied || options.ads != AdsFilter.Balanced) return SenderHistory(replied = replied)
        val m = model()
        val service = incoming.any { body ->
            body.isNotBlank() && (
                AdsJudge.looksPersonalAccount(body) ||
                    (OtpDetector.detect(body, sender)?.let { it.confidence >= OtpDetector.POPUP_THRESHOLD } == true) ||
                    (m?.guess(body, sender)?.let { it.purpose in SERVICE && it.probabilities[it.purpose.ordinal] >= SERVICE_SURE } == true)
                )
        }
        return SenderHistory(replied = false, service = service)
    }

    /**
     * Whether [input] is hidden on its own: an ad [SpamOptions.ads] hides, or, with
     * [SpamOptions.hideEachMessage], an incoming text whose listed words make it spam. Senders on
     * the spam numbers list are not hidden message by message; their whole thread is spam anyway.
     */
    fun hides(input: MessageInput): Boolean {
        if (!hidesAnything) return false
        val verdict = judge(input)
        if (!verdict.isSpam) return false
        val reason = verdict.reasons.first()
        return reason.startsWith(ADS_REASON) || (options.hideEachMessage && reason.startsWith(WORD_REASON))
    }

    /**
     * [judge], then [rules] for whatever the lists leave open. An allow-listed sender is
     * categorised with the spam scoring switched off, and never comes back as spam.
     *
     * With [SpamOptions.hideEachMessage] a listed word does not make the message (or its thread)
     * spam here: the message is hidden instead (see [hides]) and the rules judge the rest. An ad
     * [SpamOptions.ads] hides is always treated that way: one ad never sends a thread to Spam. With
     * [SpamOptions.checkContacts] a contact's text goes through the scam scoring like anyone's.
     */
    fun categorize(input: MessageInput, rules: Categorizer): CategoryResult {
        var verdict = judge(input)
        val first = verdict.reasons.firstOrNull().orEmpty()
        if (verdict.isSpam && (first.startsWith(ADS_REASON) || (options.hideEachMessage && first.startsWith(WORD_REASON)))) {
            verdict = SpamVerdict(SpamDecision.Rules, listOf("hidden:$first"))
        }
        return when (verdict.decision) {
            SpamDecision.Spam -> CategoryResult(
                MessageCategory.Spam,
                if (verdict.reasons.first().startsWith("number-list")) 0.99f else 0.9f,
                verdict.reasons,
            )
            SpamDecision.NotSpam -> {
                val r = rules.categorize(input.copy(spamRules = false))
                if (r.category == MessageCategory.Spam) {
                    CategoryResult(MessageCategory.Personal, 0.5f, verdict.reasons)
                } else {
                    r.copy(reasons = r.reasons + verdict.reasons)
                }
            }
            SpamDecision.Rules -> {
                val r = contactSpam(input, rules) ?: rules.categorize(input)
                if (verdict.reasons.isEmpty()) r else r.copy(reasons = r.reasons + verdict.reasons)
            }
        }
    }

    /** With [SpamOptions.checkContacts], the scam scoring on a contact's text when it says spam. */
    private fun contactSpam(input: MessageInput, rules: Categorizer): CategoryResult? {
        if (!options.checkContacts || !input.senderIsContact || !input.isIncoming) return null
        val r = rules.categorize(input.copy(senderIsContact = false))
        return if (r.category == MessageCategory.Spam) r.copy(reasons = r.reasons + "checked:contact") else null
    }

    /** The same lists applied with other [options]. */
    fun withOptions(options: SpamOptions): SpamFilter =
        if (options == this.options) this else SpamFilter(shared, spamSenders, allowedSenders, options, personal, model)

    /** The same lists with what the owner has taught the phone. */
    fun withPersonal(personal: PersonalLayer): SpamFilter =
        if (personal === this.personal) this else SpamFilter(shared, spamSenders, allowedSenders, options, personal, model)

    /** The ad model this filter uses, or null without one; for training [personal]. */
    fun purposeModel(): PurposeModel? = model()

    companion object {
        val EMPTY = SpamFilter()

        private const val WORD_REASON = "word-list:"
        private const val ADS_REASON = "ads:"

        /** Purposes that make a sender a service the user uses ([history]). */
        private val SERVICE = setOf(MessagePurpose.Otp, MessagePurpose.Transaction, MessagePurpose.Account, MessagePurpose.Delivery)
        private const val SERVICE_SURE = 0.5f

        private val LETTER = "[\\p{L}\\p{M}\\p{N}]"

        /** Combining marks (harakat, hamza above, …) and tatweel; dropped before matching. */
        private val IGNORED = Regex("[\\p{Mn}\\u0640]")
        /**
         * Whitespace of any kind: ASCII and Unicode spaces, line and paragraph breaks, and the
         * invisible joiners and marks people (and spammers) put between words.
         */
        private const val SPACE = "[\\s\\p{Z}\\u0085\\u180E\\u200B-\\u200F\\u2060\\uFEFF]"
        private val SPACES = Regex("$SPACE+")

        /** The text a word is matched against: [TextNormalizer.normalize] without diacritics. */
        fun normalizeText(s: String): String = IGNORED.replace(TextNormalizer.normalize(s), "")

        /** A word's identity: normalised, trimmed, single-spaced. Two words with the same key are one entry. */
        fun normalizeWord(s: String): String = normalizeText(s).replace(SPACES, " ").trim()

        /** How a phrase is stored and shown: trimmed, with every run of whitespace one plain space. */
        fun tidyPhrase(s: String): String = s.replace(SPACES, " ").trim()

        internal fun wordRegex(word: String): Regex {
            val tokens = normalizeWord(word).split(' ')
            val body = StringBuilder()
            for ((i, token) in tokens.withIndex()) {
                // Any amount of whitespace between two words, none included.
                if (i > 0) body.append("$SPACE*")
                body.append(Regex.escape(token))
            }
            return Regex("(?<!$LETTER)$body(?!$LETTER)")
        }
    }
}

/** How an entry reads in reasons and lists: prefixes end in `*`. */
val SenderPattern.label: String get() = if (isPrefix) "$value*" else value

/**
 * A [Categorizer] that applies the user's spam lists ([filter], read on every call so list edits
 * apply at once) around [base].
 */
class SpamAwareCategorizer(
    /** The rules the lists wrap. */
    val base: Categorizer = RuleCategorizer(),
    private val filter: () -> SpamFilter,
) : Categorizer {
    override fun categorize(input: MessageInput): CategoryResult = filter().categorize(input, base)
}

/** The rules under a [SpamAwareCategorizer], for callers that apply a [SpamFilter] themselves. */
fun Categorizer.withoutSpamLists(): Categorizer = (this as? SpamAwareCategorizer)?.base ?: this
