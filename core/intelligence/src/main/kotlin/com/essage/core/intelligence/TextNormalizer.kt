package com.essage.core.intelligence

/**
 * Text helpers shared by every rule in this module.
 *
 * [normalize] returns a string of the **same length** as its input, so an index found in the
 * normalised text is also an index into the original body. That is what lets extractors report
 * ranges into the text the user sees while matching against a cleaned-up copy.
 */
object TextNormalizer {

    /**
     * Same-length normalisation:
     * - digits of any script (Persian ۰-۹, Arabic-Indic ٠-٩, full-width, …) become ASCII,
     * - Arabic thousands/decimal separators become `,` / `.`, Persian `؟` becomes `?`,
     * - Arabic yeh/kaf/alef variants become their Persian/bare forms,
     * - curly apostrophes become `'`,
     * - ZWNJ, bidi controls and odd spaces become a plain space, dash variants become `-`,
     * - everything else is lower-cased.
     */
    fun normalize(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) out[i] = normalizeChar(s[i])
        return String(out)
    }

    fun normalizeChar(c: Char): Char = when {
        c in '0'..'9' -> c
        Character.isDigit(c) -> '0' + Character.digit(c, 10)
        else -> when (c.code) {
            0x066B -> '.' // Arabic decimal separator
            0x066C -> ',' // Arabic thousands separator
            0x061F -> '?' // Arabic/Persian question mark
            0x066A -> '%' // Arabic percent sign
            0x061B -> ';' // Arabic semicolon
            0xFF1A -> ':'
            0x2018, 0x2019, 0x02BC -> '\'' // curly apostrophes -> straight, so "what's" keywords match
            0x00A0, 0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0x202F, 0x2009, 0x2007, 0x061C,
            0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069 -> ' '
            0x2010, 0x2011, 0x2012, 0x2013, 0x2014, 0x2212 -> '-'
            0x064A, 0x0649 -> 'ی' // Arabic yeh / alef maksura -> Persian yeh
            0x0643 -> 'ک' // Arabic kaf -> Persian keheh
            0x0623, 0x0625, 0x0622, 0x0671 -> 'ا' // hamza/madda/wasla alef -> bare alef
            0x0629 -> 'ه' // teh marbuta -> heh
            0x0624 -> 'و' // waw with hamza -> waw
            else -> c.lowercaseChar()
        }
    }

    /** Only converts digits (Persian, Arabic-Indic, any Unicode Nd) to ASCII; nothing else changes. */
    fun toAsciiDigits(s: String): String {
        if (s.all { it in '0'..'9' || !Character.isDigit(it) }) return s
        val sb = StringBuilder(s.length)
        for (c in s) sb.append(if (c !in '0'..'9' && Character.isDigit(c)) '0' + Character.digit(c, 10) else c)
        return sb.toString()
    }

    /** True when most letters in [s] are Arabic-script (Persian, Arabic, Urdu, …). */
    fun isMostlyArabicScript(s: String): Boolean {
        var arabic = 0
        var other = 0
        for (c in s) {
            if (!c.isLetter()) continue
            if (isArabicScript(c)) arabic++ else other++
        }
        return arabic > 0 && arabic >= other
    }

    fun isArabicScript(c: Char): Boolean {
        val b = Character.UnicodeBlock.of(c)
        return b == Character.UnicodeBlock.ARABIC ||
            b == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A ||
            b == Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B ||
            b == Character.UnicodeBlock.ARABIC_SUPPLEMENT
    }

    /**
     * Builds a matcher for keyword alternatives written as small regex fragments. Fragments are
     * normalised like message text, and a space inside a fragment matches any run of whitespace.
     * In an Arabic-script fragment each letter also takes tatweel and vowel marks after it, and a
     * space may be missing or be a ZWNJ (a space once normalised): "کدتایید" and "کد‌تایید" match "کد تایید".
     *
     * [suffixes] lets the last word take a suffix (Persian `حسابتان`, English plurals); when false
     * the match must end at a word boundary.
     */
    internal fun keywords(vararg fragments: String, suffixes: Boolean = false): Regex {
        val body = fragments.joinToString("|") { f -> tolerant(normalize(f)) }
        val right = if (suffixes) "" else "(?![\\p{L}\\p{M}\\p{N}])"
        return Regex("(?<![\\p{L}\\p{M}\\p{N}])(?:$body)$right")
    }
}

/** Tatweel and the Arabic vowel marks, which do not change a word. */
private const val ARABIC_MARKS = "[\\u0640\\u064B-\\u065F\\u0670]*"

private fun tolerant(fragment: String): String {
    val arabic = fragment.any { it.isLetter() && TextNormalizer.isArabicScript(it) }
    if (!arabic) return fragment.replace(" ", "\\s+")
    val sb = StringBuilder(fragment.length * 3)
    for (c in fragment) {
        when {
            c == ' ' -> sb.append("\\s*")
            c.isLetter() && TextNormalizer.isArabicScript(c) -> sb.append(c).append(ARABIC_MARKS)
            else -> sb.append(c)
        }
    }
    return sb.toString()
}
