package com.essage.core.intelligence

/**
 * What [PurposeModel] and [PersonalLayer] read from a message: hashed letter patterns, words and a
 * few facts about the sender and the text. The trainer, the shipped model and the on-phone
 * learning all use this one featurizer, so a feature means the same thing everywhere.
 *
 * Letter patterns (two to four characters) are read from a cleaned copy of the text: digits of any
 * script become ASCII, every run of digits becomes one `0`, links become one mark, Persian and
 * Arabic letter variants become one form ([TextNormalizer]) and runs of whitespace become one
 * space. A pattern survives typos and needs no word splitting, which suits Persian.
 *
 * A feature is the FNV-1a hash of its name, so the model stores numbers, not text.
 */
object PurposeFeatures {

    /** Longer texts are cut here: the first part says what a message is for. */
    const val MAX_CHARS = 1_000

    private const val LINK = " ⓤ "

    private val URL = Regex(
        "(?i)(?:https?://|www\\.)\\S+|\\b[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\." +
            "(?:ir|com|net|org|me|co|io|link|li|app|shop|info|biz|xyz|site|online|eu|to|ly|gl)(?:/\\S*)?",
    )
    private val DIGITS = Regex("[0-9]+")
    private val SPACES = Regex("[\\s\\p{Z}]+")
    private val WORD_BREAK = Regex("[^\\p{L}\\p{M}\\p{N}ⓤ]+")

    /** The text the letter patterns are read from; see the class docs. */
    fun clean(body: String): String {
        var t = TextNormalizer.normalize(if (body.length > MAX_CHARS) body.substring(0, MAX_CHARS) else body)
        t = URL.replace(t, LINK)
        t = DIGITS.replace(t, "0")
        return SPACES.replace(t, " ").trim()
    }

    /** The message's features: distinct hashes, sorted. */
    fun of(body: String, sender: String?): IntArray {
        val found = HashSet<Int>()
        val text = clean(body)
        val padded = " $text "
        // Letter patterns of two to four characters (code points), hashed in place: the same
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
            for (n in 1..4) {
                if (i + n > k) break
                for (u in starts[i + n - 1] until starts[i + n]) {
                    val c = padded[u]
                    if (c != ' ') blank = false
                    h = (h xor c.code) * PRIME
                }
                if (n >= 2 && !blank) found += h
            }
        }
        for (word in text.split(WORD_BREAK)) {
            if (word.length >= 2) found += hash("w:$word")
        }
        found += hash("m:sender=" + SenderKind.of(sender, body).name)
        if (LINK.trim() in text) found += hash("m:link")
        if (body.codePoints().anyMatch { isEmoji(it) }) found += hash("m:emoji")
        found += hash(
            "m:len=" + when {
                text.length < 40 -> "short"
                text.length < 120 -> "medium"
                else -> "long"
            },
        )
        return found.toIntArray().also { it.sort() }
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
}
