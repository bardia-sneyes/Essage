package com.essage.core.mms

/** Conversions between user-facing addresses and MMS PDU address syntax (`+1555/TYPE=PLMN`). */
object MmsAddresses {
    private val typeSuffix = Regex("""/TYPE=[A-Za-z0-9._-]+$""", RegexOption.IGNORE_CASE)
    private val phoneSeparators = Regex("""[\s()\-.]""")

    /** "+15550100/TYPE=PLMN" -> "+15550100"; emails and plain values are returned trimmed. */
    fun normalize(raw: String): String = raw.trim().replace(typeSuffix, "").trim()

    /**
     * "+15550100" -> "+15550100/TYPE=PLMN" (visual separators removed). Email addresses and
     * values that already carry a `/TYPE=` suffix are returned unchanged (trimmed).
     */
    fun toPdu(address: String): String {
        val a = address.trim()
        if (a.isEmpty() || isEmail(a)) return a
        val ascii = asciiDigitsNoMarks(a)
        if (typeSuffix.containsMatchIn(ascii)) return ascii
        return ascii.replace(phoneSeparators, "") + "/TYPE=PLMN"
    }

    /**
     * Persian, Arabic and other Unicode digits become 0-9, and invisible marks (bidi, ZWNJ) and
     * non-ASCII spaces (NBSP) are dropped: the MMSC only understands an ASCII PLMN address.
     */
    private fun asciiDigitsNoMarks(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            i += Character.charCount(cp)
            when {
                Character.isDigit(cp) -> out.append('0' + Character.digit(cp, 10))
                Character.getType(cp) == Character.FORMAT.toInt() -> Unit
                Character.isSpaceChar(cp) || Character.isWhitespace(cp) -> Unit
                else -> out.appendCodePoint(cp)
            }
        }
        return out.toString()
    }

    /** True when [address] looks like an RFC 822 address rather than a phone number. */
    fun isEmail(address: String): Boolean = address.contains('@')
}
