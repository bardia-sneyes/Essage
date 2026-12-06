package com.essage.core.intelligence

import java.util.Locale

/**
 * One entry of the spam numbers list or the "not spam" allow list.
 *
 * [value] is a phone number, a short code or an alphanumeric sender id ("BANK-ALERT") as the user
 * typed it. With [isPrefix] it matches every sender that starts with it ("+98990", "1400",
 * "PROMO"); otherwise it matches that one sender.
 *
 * Phone numbers are compared without needing the user's country: a number written
 * internationally (`+98 912…`, `0098 912…`), nationally with a trunk zero (`0912…`) or as bare
 * digits is reduced to its national significant number, using the ITU country-code lengths.
 * Exact entries also match on the last [SIGNIFICANT_DIGITS] digits, like the block list does.
 */
data class SenderPattern(val value: String, val isPrefix: Boolean = false) {

    /** Normalised identity, for de-duplication: two entries with the same key are the same entry. */
    val key: String = keyOf(value, isPrefix)

    /** [value] reduced for matching, once, instead of on every comparison. */
    internal val address: Address? = Address.of(value)

    fun matches(sender: String?): Boolean {
        if (sender.isNullOrBlank()) return false
        return matchesAddress(Address.of(sender))
    }

    /** [matches] for a sender already reduced with [Address.of]. */
    internal fun matchesAddress(s: Address?): Boolean {
        val p = address ?: return false
        s ?: return false
        if (p.isPhone != s.isPhone) return false
        if (!p.isPhone) return if (isPrefix) s.text.startsWith(p.text) else s.text == p.text
        return if (isPrefix) phonePrefix(p, s) else samePhone(p, s)
    }

    companion object {
        const val SIGNIFICANT_DIGITS = 10

        /** Reads what the user typed; a trailing `*` makes it a prefix. Null for blank input. */
        fun parse(text: String, prefix: Boolean = false): SenderPattern? {
            var t = TextNormalizer.toAsciiDigits(text.trim())
            var isPrefix = prefix
            if (t.endsWith("*")) {
                isPrefix = true
                t = t.trimEnd('*').trim()
            }
            if (Address.of(t) == null) return null
            return SenderPattern(t, isPrefix)
        }

        private fun keyOf(value: String, prefix: Boolean): String {
            val a = Address.of(value) ?: return ""
            return when {
                !a.isPhone && prefix -> "id*:${a.text}"
                !a.isPhone -> "id:${a.text}"
                prefix -> "tel*:${if (a.form == Form.International) "+" else ""}${a.digits}"
                else -> "tel:${a.nsn.takeLast(SIGNIFICANT_DIGITS)}"
            }
        }

        private fun samePhone(a: Address, b: Address): Boolean {
            if (a.cc != null && b.cc != null && a.cc != b.cc) return false
            if (a.nsn == b.nsn) return true
            return a.digits.length >= SIGNIFICANT_DIGITS && b.digits.length >= SIGNIFICANT_DIGITS &&
                a.digits.takeLast(SIGNIFICANT_DIGITS) == b.digits.takeLast(SIGNIFICANT_DIGITS)
        }

        private fun phonePrefix(p: Address, s: Address): Boolean = when (p.form) {
            Form.International -> when (s.form) {
                Form.International, Form.Raw -> s.digits.startsWith(p.digits)
                // A national number is assumed to be from the prefix's country.
                Form.National -> p.cc != null && p.nsn.isNotEmpty() && s.nsn.startsWith(p.nsn)
            }
            Form.National -> when (s.form) {
                Form.National -> s.digits.startsWith(p.digits)
                Form.International -> s.nsn.startsWith(p.nsn)
                Form.Raw -> s.digits.startsWith(p.digits)
            }
            Form.Raw -> s.digits.startsWith(p.digits) || s.nsn.startsWith(p.digits)
        }
    }
}

internal enum class Form { International, National, Raw }

/** A sender address reduced to what the comparisons need. */
internal class Address(
    val isPhone: Boolean,
    /** Alphanumeric ids: lower-case, no whitespace. */
    val text: String,
    val form: Form = Form.Raw,
    /** Every digit, without the `+` / `00` international prefix. */
    val digits: String = "",
    val cc: String? = null,
    /** National significant number: no country code, no trunk zero. */
    val nsn: String = "",
) {
    companion object {
        fun of(raw: String): Address? {
            val t = TextNormalizer.toAsciiDigits(raw.trim())
            if (t.isEmpty()) return null
            if (!isPhoneLike(t)) {
                val text = t.lowercase(Locale.ROOT).filterNot { it.isWhitespace() }
                return if (text.isEmpty()) null else Address(isPhone = false, text = text)
            }
            val all = t.filter { it in '0'..'9' }
            return when {
                t.startsWith("+") || all.startsWith("00") -> {
                    val digits = if (t.startsWith("+")) all else all.substring(2)
                    val cc = CountryCodes.split(digits)
                    Address(true, digits, Form.International, digits, cc, if (cc != null) digits.substring(cc.length) else digits)
                }
                all.startsWith("0") -> Address(true, all, Form.National, all, null, all.substring(1))
                else -> Address(true, all, Form.Raw, all, null, all)
            }
        }

        /** Digits plus the usual separators; same rule as the block list. */
        private fun isPhoneLike(s: String): Boolean {
            var digits = 0
            for (c in s) {
                when {
                    c in '0'..'9' -> digits++
                    c == '+' || c == '-' || c == '.' || c == '(' || c == ')' || c == ' ' -> Unit
                    else -> return false
                }
            }
            return digits > 0
        }
    }
}

/** ITU-T E.164 country calling codes are prefix-free: 1 or 7, a fixed set of two-digit codes, else three digits. */
internal object CountryCodes {
    private val TWO = setOf(
        "20", "27", "30", "31", "32", "33", "34", "36", "39", "40", "41", "43", "44", "45", "46", "47", "48",
        "49", "51", "52", "53", "54", "55", "56", "57", "58", "60", "61", "62", "63", "64", "65", "66", "81",
        "82", "84", "86", "90", "91", "92", "93", "94", "95", "98",
    )

    /** The country code at the start of [digits], or null when too short to tell. */
    fun split(digits: String): String? = when {
        digits.isEmpty() -> null
        digits[0] == '1' || digits[0] == '7' -> digits.substring(0, 1)
        digits.length >= 2 && digits.substring(0, 2) in TWO -> digits.substring(0, 2)
        digits.length >= 3 -> digits.substring(0, 3)
        else -> null
    }
}

/**
 * A list of [SenderPattern]s ready for lookups: each pattern is reduced once, and the entries are
 * split by kind so a sender is only compared with the patterns that can match it. [first] returns the
 * earliest matching entry in list order, like `firstOrNull { it.matches(sender) }`.
 */
internal class SenderIndex(private val entries: List<SenderPattern>) {
    /** Exact alphanumeric ids: id -> position of the first entry with it. */
    private val exactIds = HashMap<String, Int>()
    private val idPrefixes = ArrayList<Int>()
    private val phones = ArrayList<Int>()

    init {
        entries.forEachIndexed { i, p ->
            val a = p.address ?: return@forEachIndexed
            when {
                a.isPhone -> phones.add(i)
                p.isPrefix -> idPrefixes.add(i)
                else -> exactIds.putIfAbsent(a.text, i)
            }
        }
    }

    fun first(sender: String?): SenderPattern? {
        if (entries.isEmpty() || sender.isNullOrBlank()) return null
        return firstFor(Address.of(sender))
    }

    fun firstFor(sender: Address?): SenderPattern? {
        sender ?: return null
        var best = Int.MAX_VALUE
        if (sender.isPhone) {
            for (i in phones) if (entries[i].matchesAddress(sender)) { best = i; break }
        } else {
            exactIds[sender.text]?.let { best = it }
            for (i in idPrefixes) {
                if (i >= best) break
                if (entries[i].matchesAddress(sender)) { best = i; break }
            }
        }
        return entries.getOrNull(best)
    }
}
