package com.essage.core.intelligence

/**
 * What [PurposeModel] and [PersonalLayer] read from a message: hashed letter patterns, words, word
 * pairs and a few facts about the sender and the text. The trainer, the shipped model and the
 * on-phone learning all use this one featurizer, so a feature means the same thing everywhere.
 *
 * Letter patterns (two to five characters), words and pairs of neighbouring words are read from a
 * cleaned copy of the text: digits of any script become ASCII, every run of digits becomes one `0`,
 * links become one mark, Persian and Arabic letter variants become one form ([TextNormalizer]) and
 * runs of whitespace become one space. A pattern survives typos and needs no word splitting, which
 * suits Persian.
 *
 * The facts ("m:" features) say what kinds of things the text holds, never their values: an amount
 * of money, a date, a phone number, a long number, a percentage, a dialling code, emoji.
 *
 * A feature is the FNV-1a hash of its name, so the model stores numbers, not text.
 */
object PurposeFeatures {

    /** Longer texts are cut here: the first part says what a message is for. */
    const val MAX_CHARS = 1_000

    /** The longest letter pattern, in characters. */
    private const val MAX_PATTERN = 5

    private const val LINK = " ⓤ "

    private val URL = Regex(
        "(?i)(?:https?://|www\\.)\\S+|\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\." +
            "(?:ir|com|net|org|me|co|io|link|li|app|shop|info|biz|xyz|site|online|eu|to|ly|gl)(?:/\\S*)?",
    )
    private val DIGITS = Regex("[0-9]+")
    private val SPACES = Regex("[\\s\\p{Z}]+")
    private val WORD_BREAK = Regex("[^\\p{L}\\p{M}\\p{N}ⓤ]+")

    private val AMOUNT = Regex("[0-9][0-9,٬./]*\\s*(?:هزار |میلیون |میلیارد )?(?:ریال|ريال|تومان|تومن|تومن|rials?|irr|toman|usd|eur|gbp|inr|aed|\\$|€|£|₹)|[$€£₹]\\s?[0-9]|(?:rs\\.?|inr|usd|aed) ?[0-9]")
    private val PERCENT = Regex("[0-9]\\s?[%٪]|[%٪]\\s?[0-9]|[0-9]\\s?درصد|percent")
    private val DATE = Regex("(?<![0-9])[0-9]{1,4}[/.\\-][0-9]{1,2}[/.\\-][0-9]{1,4}(?![0-9])")
    private val TIME = Regex("(?<![0-9])[0-9]{1,2}:[0-9]{2}(?![0-9])")
    private val PHONE = Regex("(?<![0-9])(?:0[0-9]{2,3}[\\s-]?[0-9]{7,8}|09[0-9]{9}|\\+?[1-9][0-9]{10,12})(?![0-9])")
    private val DIAL = Regex("[*#][0-9]+(?:[*#][0-9]+)*[*#]")
    private val LATIN_CODE = Regex("(?<![a-z0-9])(?=[a-z0-9_-]{5,16}(?![a-z0-9]))(?=[0-9_-]*[a-z])(?=[a-z_-]*[0-9])[a-z0-9_-]+")
    private val HANDLE = Regex("(?<![\\p{L}0-9])[@#][\\p{L}_][\\p{L}\\p{N}_]+")
    private val MASKED = Regex("[0-9][*x]{2,}|[*x]{2,}[0-9]")

    /** The text the letter patterns are read from; see the class docs. */
    fun clean(body: String): String = collapse(normalized(body))

    private fun normalized(body: String): String =
        TextNormalizer.normalize(if (body.length > MAX_CHARS) body.substring(0, MAX_CHARS) else body)

    private fun collapse(normal: String): String {
        var t = URL.replace(normal, LINK)
        t = DIGITS.replace(t, "0")
        return SPACES.replace(t, " ").trim()
    }

    /** The message's features: distinct hashes, sorted. */
    fun of(body: String, sender: String?): IntArray {
        val normal = normalized(body)
        val text = collapse(normal)
        val found = Bag(text.length * 5 + 48)
        val padded = " $text "
        // Letter patterns of two to five characters (code points), hashed in place: the same
        // value as hash("c:" + pattern), without building the strings.
        val starts = IntArray(padded.codePointCount(0, padded.length) + 1)
        var at = 0
        var k = 0
        while (at < padded.length) {
            starts[k++] = at
            at += Character.charCount(padded.codePointAt(at))
        }
        starts[k] = padded.length
        for (i in 0 until k) {
            var h = PATTERN
            var blank = true
            for (n in 1..MAX_PATTERN) {
                if (i + n > k) break
                for (u in starts[i + n - 1] until starts[i + n]) {
                    val c = padded[u]
                    if (c != ' ') blank = false
                    h = (h xor c.code) * PRIME
                }
                if (n >= 2 && !blank) found += h
            }
        }
        var previous: String? = null
        for (word in text.split(WORD_BREAK)) {
            if (word.isEmpty()) continue
            if (word.length >= 2) found += hash("w:$word")
            if (previous != null) found += hash("b:$previous $word")
            previous = word
        }
        facts(body, normal, text, sender, found)
        return found.sortedDistinct()
    }

    /** The "m:" features: what kinds of things the text holds. [normal] still has its digits and links. */
    private fun facts(body: String, normal: String, text: String, sender: String?, found: Bag) {
        found += hash("m:sender=" + SenderKind.of(sender, body).name)
        val links = text.count { it == 'ⓤ' }
        if (links > 0) found += hash("m:link")
        if (links > 1) found += hash("m:links")
        var emoji = 0
        var i = 0
        while (i < body.length) {
            val cp = body.codePointAt(i)
            if (isEmoji(cp)) emoji++
            i += Character.charCount(cp)
        }
        if (emoji > 0) found += hash("m:emoji")
        if (emoji > 3) found += hash("m:emojis")
        found += hash(
            "m:len=" + when {
                text.length < 40 -> "short"
                text.length < 120 -> "medium"
                text.length < 320 -> "long"
                else -> "longer"
            },
        )
        val lines = body.count { it == '\n' } + 1
        found += hash(
            "m:lines=" + when {
                lines == 1 -> "one"
                lines <= 3 -> "few"
                lines <= 7 -> "some"
                else -> "many"
            },
        )
        if (AMOUNT.containsMatchIn(normal)) found += hash("m:amount")
        if (PERCENT.containsMatchIn(normal)) found += hash("m:percent")
        if (DATE.containsMatchIn(normal)) found += hash("m:date")
        if (TIME.containsMatchIn(normal)) found += hash("m:time")
        if (PHONE.containsMatchIn(normal)) found += hash("m:phone")
        if (DIAL.containsMatchIn(normal)) found += hash("m:dial")
        if (MASKED.containsMatchIn(normal)) found += hash("m:masked")
        if (HANDLE.containsMatchIn(normal)) found += hash("m:handle")
        if ('!' in normal) found += hash("m:exclaim")
        if ('?' in normal) found += hash("m:question")
        // Runs of digits by length, and how much of the text is digits; links don't count.
        val plain = URL.replace(normal, " ")
        if (LATIN_CODE.containsMatchIn(plain)) found += hash("m:lettercode")
        var digits = 0
        var letters = 0
        var latin = 0
        var run = 0
        var short = false
        var code = false
        var long = false
        var longer = false
        for (n in 0..plain.length) {
            val c = if (n < plain.length) plain[n] else ' '
            if (c in '0'..'9') {
                run++
                digits++
                continue
            }
            when {
                run in 1..3 -> short = true
                run in 4..8 -> code = true
                run in 9..12 -> long = true
                run > 12 -> longer = true
            }
            run = 0
            if (c.isLetter()) {
                letters++
                if (c in 'a'..'z') latin++
            }
        }
        if (short) found += hash("m:digits=short")
        if (code) found += hash("m:digits=code")
        if (long) found += hash("m:digits=long")
        if (longer) found += hash("m:digits=longer")
        if (digits == 0) found += hash("m:digits=none")
        if (digits * 4 > letters) found += hash("m:digits=many")
        if (letters > 0) {
            found += hash(
                "m:script=" + when {
                    latin * 10 >= letters * 9 -> "latin"
                    latin * 10 <= letters -> "other"
                    else -> "mixed"
                },
            )
        }
    }

    /** The feature for a whole word, as [of] makes it; for checks that a word left no trace. */
    fun wordFeature(word: String): Int = hash("w:" + clean(word))

    /** 32-bit FNV-1a over the UTF-16 units of [s]: the same on every JVM and on Android. */
    fun hash(s: CharSequence): Int {
        var h = OFFSET
        for (i in s.indices) h = (h xor s[i].code) * PRIME
        return h
    }

    private const val OFFSET = -0x7ee3623b // 2166136261
    private const val PRIME = 16_777_619

    /** The hash of `"c:"`, where every letter pattern's hash starts. */
    private val PATTERN = hash("c:")

    private fun isEmoji(cp: Int): Boolean =
        cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp == 0xFE0F

    /** A growing list of hashes; [sortedDistinct] is the feature array. */
    private class Bag(capacity: Int) {
        private var items = IntArray(capacity)
        private var size = 0

        operator fun plusAssign(h: Int) {
            if (size == items.size) items = items.copyOf(size * 2)
            items[size++] = h
        }

        fun sortedDistinct(): IntArray {
            java.util.Arrays.sort(items, 0, size)
            var n = 0
            for (i in 0 until size) {
                if (i == 0 || items[i] != items[i - 1]) items[n++] = items[i]
            }
            return items.copyOf(n)
        }
    }
}
