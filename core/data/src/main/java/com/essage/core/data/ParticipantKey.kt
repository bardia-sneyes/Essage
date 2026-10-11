package com.essage.core.data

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

    /** Normalized form of one address; empty for a blank address. */
    fun normalize(address: String): String {
        val trimmed = address.trim()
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
     * and e-mail addresses, are not.
     */
    fun isPhoneNumber(address: String): Boolean {
        var digits = 0
        for (c in address.trim()) {
            when {
                c in '0'..'9' -> digits++
                c == '+' || c == '-' || c == '.' || c == '(' || c == ')' || c == ' ' -> Unit
                else -> return false
            }
        }
        return digits > 0
    }
}
