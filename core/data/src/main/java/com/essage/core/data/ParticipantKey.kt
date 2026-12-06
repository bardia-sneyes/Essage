package com.essage.core.data

import com.essage.core.intelligence.TextNormalizer
import java.util.Locale

/**
 * A stable identity for "who a conversation is with" that survives the Telephony provider
 * deleting and re-creating thread ids (and moving to a new phone via backup).
 *
 * Pure Kotlin so it can be unit tested on the JVM.
 */
object ParticipantKey {

    /**
     * Phone numbers are compared on their last [SIGNIFICANT_DIGITS] digits, so "+1 555-010-0199",
     * "15550100199" and "(555) 010-0199" are the same person. Close to what the framework's own
     * loose number comparison does, without needing a country.
     */
    const val SIGNIFICANT_DIGITS = 10

    /**
     * Normalized form of one address; empty for a blank address. Persian and Arabic-Indic digits
     * count as their ASCII twins, so a number typed on a Persian keyboard gets the same key as the
     * one telephony stores.
     */
    fun normalize(address: String): String {
        val trimmed = TextNormalizer.toAsciiDigits(address).trim()
        if (trimmed.isEmpty()) return ""
        if (!isPhoneNumber(trimmed)) {
            // Sender ids ("BANK-ALERT") and e-mail addresses: case and spacing do not matter.
            return trimmed.lowercase(Locale.ROOT).filterNot { it.isWhitespace() }
        }
        val digits = trimmed.filter { it in '0'..'9' }
        return if (digits.length > SIGNIFICANT_DIGITS) digits.takeLast(SIGNIFICANT_DIGITS) else digits
    }

    /** Sorted, de-duplicated, comma-joined normalized addresses. Order of [addresses] is irrelevant. */
    fun of(addresses: Collection<String>): String =
        addresses.asSequence()
            .map(::normalize)
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .joinToString(",")

    /**
     * True for something that looks like a dialable number: digits plus the usual separators
     * (`+ - . ( ) space`), and at least one digit. Sender ids such as "BANK-ALERT" or "1-800-FLOWERS",
     * and e-mail addresses, are not. Persian and Arabic-Indic digits count as digits.
     */
    fun isPhoneNumber(address: String): Boolean {
        var digits = 0
        for (c in TextNormalizer.toAsciiDigits(address).trim()) {
            when {
                c in '0'..'9' -> digits++
                c == '+' || c == '-' || c == '.' || c == '(' || c == ')' || c == ' ' -> Unit
                else -> return false
            }
        }
        return digits > 0
    }

    /**
     * The digits an explicit international number carries before its last [SIGNIFICANT_DIGITS]:
     * the country code of "+1 555 010 0199" is "1", of "0044 20 7946 0000" "44". Empty when
     * [address] has no international marker (`+` or `00`), is not a phone number, or is short.
     * The country code is not looked up, so a trunk zero ("+44 (0)...") may trail it.
     */
    internal fun countryPrefix(address: String): String {
        val text = TextNormalizer.toAsciiDigits(address).trim()
        if (!isPhoneNumber(text)) return ""
        val digits = text.filter { it in '0'..'9' }
        val international = when {
            text.startsWith("+") -> digits
            text.startsWith("00") -> digits.drop(2)
            else -> return ""
        }
        return if (international.length > SIGNIFICANT_DIGITS) international.dropLast(SIGNIFICANT_DIGITS) else ""
    }

    /**
     * True unless both addresses carry an explicit country code and the two differ, so "+1 555 010
     * 0199" and "+44 555 010 0199" (the same last 10 digits) are different people. The codes are
     * compared as prefixes of each other, which keeps "+44 (0)..." equal to "+44 ...": when in
     * doubt the numbers count as the same, because the caller uses this to decide a block applies.
     */
    internal fun sameCountry(a: String, b: String): Boolean {
        val x = countryPrefix(a)
        val y = countryPrefix(b)
        return x.isEmpty() || y.isEmpty() || x.startsWith(y) || y.startsWith(x)
    }
}
