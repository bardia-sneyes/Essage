package com.essage.app.util

/** Comparing addresses as the provider stores them, which may or may not carry a country code. */
object Addresses {
    /** Digits compared from the end, enough to ignore a country code or trunk prefix. */
    private const val SIGNIFICANT_DIGITS = 9

    /** Persian and Arabic-Indic digits to ASCII, so "۰۹۱۲" and "0912" are the same number. */
    fun asciiDigits(value: String): String {
        if (value.all { it.code < 0x80 }) return value
        return buildString(value.length) {
            for (c in value) {
                val d = if (c.isDigit()) Character.digit(c, 10) else -1
                append(if (d >= 0) '0' + d else c)
            }
        }
    }

    /**
     * True when [rawA] and [rawB] are the same sender, e.g. "+33 6 12 34 56 78" and "0612345678".
     * Alphanumeric senders ("BANK") must match exactly, ignoring case.
     */
    fun same(rawA: String, rawB: String): Boolean {
        val a = asciiDigits(rawA)
        val b = asciiDigits(rawB)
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
