package com.essage.app.util

/** Comparing addresses as the provider stores them, which may or may not carry a country code. */
object Addresses {
    /** Digits compared from the end, enough to ignore a country code or trunk prefix. */
    private const val SIGNIFICANT_DIGITS = 9

    /**
     * True when [a] and [b] are the same sender, e.g. "+33 6 12 34 56 78" and "0612345678".
     * Alphanumeric senders ("BANK") must match exactly, ignoring case.
     */
    fun same(a: String, b: String): Boolean {
        if (a.equals(b, ignoreCase = true)) return true
        if (a.any { it.isLetter() } || b.any { it.isLetter() }) return false
        val da = a.filter { it.isDigit() }
        val db = b.filter { it.isDigit() }
        if (da.isEmpty() || db.isEmpty()) return false
        if (da == db) return true
        return da.length >= SIGNIFICANT_DIGITS && db.length >= SIGNIFICANT_DIGITS &&
            da.takeLast(SIGNIFICANT_DIGITS) == db.takeLast(SIGNIFICANT_DIGITS)
    }
}
