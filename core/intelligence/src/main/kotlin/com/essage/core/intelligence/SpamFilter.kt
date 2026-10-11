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
 * The user's on-device spam lists, compiled for matching. Immutable and thread-safe; build a new
 * one when a list changes.
 *
 * Decision order ([judge]):
 * 1. Sender on the allow list: [SpamDecision.NotSpam] (beats every rule and both lists).
 * 2. Sender on the spam numbers list (exact or prefix): [SpamDecision.Spam]. This is the user's
 *    explicit word, so it applies to contacts and one-time codes too.
 * 3. A spam word or phrase in the text: [SpamDecision.Spam], unless the sender is a saved
 *    contact or the message is a one-time code.
 * 4. Otherwise [SpamDecision.Rules].
 *
 * Words match case-insensitively on whole words or phrases after [TextNormalizer.normalize]
 * (Persian/Arabic letter variants, digits, ZWNJ) with diacritics and tatweel removed. Between two
 * Arabic-script words a space, a ZWNJ or nothing at all matches, since Persian writes compounds
 * all three ways.
 */
class SpamFilter(
    words: Collection<String> = emptyList(),
    val spamSenders: List<SenderPattern> = emptyList(),
    val allowedSenders: List<SenderPattern> = emptyList(),
) {
    private val compiled: List<Pair<String, Regex>> = words.asSequence()
        .map { it.trim() }
        .filter { normalizeWord(it).isNotEmpty() }
        .distinctBy { normalizeWord(it) }
        .map { it to wordRegex(it) }
        .toList()

    val words: List<String> get() = compiled.map { it.first }

    val isEmpty: Boolean get() = compiled.isEmpty() && spamSenders.isEmpty() && allowedSenders.isEmpty()

    fun allowedEntry(sender: String?): SenderPattern? = allowedSenders.firstOrNull { it.matches(sender) }

    fun listedEntry(sender: String?): SenderPattern? = spamSenders.firstOrNull { it.matches(sender) }

    /** Listed words found in [body], in list order. */
    fun matchedWords(body: String): List<String> {
        if (compiled.isEmpty() || body.isBlank()) return emptyList()
        val text = normalizeText(body)
        return compiled.filter { (_, regex) -> regex.containsMatchIn(text) }.map { it.first }
    }

    /** The lists' verdict on [input]; see the class docs for the order. */
    fun judge(input: MessageInput): SpamVerdict {
        if (!input.isIncoming) return SpamVerdict(SpamDecision.Rules)
        allowedEntry(input.sender)?.let { return SpamVerdict(SpamDecision.NotSpam, listOf("allow-list:${it.label}")) }
        listedEntry(input.sender)?.let { return SpamVerdict(SpamDecision.Spam, listOf("number-list:${it.label}")) }
        val matched = matchedWords(input.body)
        if (matched.isEmpty()) return SpamVerdict(SpamDecision.Rules)
        if (input.senderIsContact) return SpamVerdict(SpamDecision.Rules, listOf("exempt:contact"))
        val otp = OtpDetector.detect(input.body, input.sender)
        if (otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD) {
            return SpamVerdict(SpamDecision.Rules, listOf("exempt:otp"))
        }
        return SpamVerdict(SpamDecision.Spam, matched.map { "word-list:$it" })
    }

    /**
     * [judge], then [rules] for whatever the lists leave open. An allow-listed sender is
     * categorised with the spam scoring switched off, and never comes back as spam.
     */
    fun categorize(input: MessageInput, rules: Categorizer): CategoryResult {
        val verdict = judge(input)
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
                val r = rules.categorize(input)
                if (verdict.reasons.isEmpty()) r else r.copy(reasons = r.reasons + verdict.reasons)
            }
        }
    }

    companion object {
        val EMPTY = SpamFilter()

        private val LETTER = "[\\p{L}\\p{M}\\p{N}]"

        /** Combining marks (harakat, hamza above, …) and tatweel; dropped before matching. */
        private val IGNORED = Regex("[\\p{Mn}\\u0640]")
        private val SPACES = Regex("\\s+")

        /** The text a word is matched against: [TextNormalizer.normalize] without diacritics. */
        fun normalizeText(s: String): String = IGNORED.replace(TextNormalizer.normalize(s), "")

        /** A word's identity: normalised, trimmed, single-spaced. Two words with the same key are one entry. */
        fun normalizeWord(s: String): String = normalizeText(s).trim().replace(SPACES, " ")

        internal fun wordRegex(word: String): Regex {
            val tokens = normalizeWord(word).split(' ')
            val body = StringBuilder()
            for ((i, token) in tokens.withIndex()) {
                if (i > 0) {
                    val joinable = TextNormalizer.isArabicScript(tokens[i - 1].last()) &&
                        TextNormalizer.isArabicScript(token.first())
                    body.append(if (joinable) "\\s*" else "\\s+")
                }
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
