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
        if (a.isEmpty() || isEmail(a) || typeSuffix.containsMatchIn(a)) return a
        return a.replace(phoneSeparators, "") + "/TYPE=PLMN"
    }

    /** True when [address] looks like an RFC 822 address rather than a phone number. */
    fun isEmail(address: String): Boolean = address.contains('@')
}
