package com.essage.app.util

import java.io.ByteArrayOutputStream

/** Recipients and optional body from an sms:/smsto:/mms:/mmsto: URI. */
data class SmsUriTarget(val addresses: List<String>, val body: String?)

object SmsUri {
    private val phoneLike = Regex("^[+0-9 ()\\-.]+$")

    /**
     * Parses the still-encoded scheme-specific part, e.g. "+1%20555%200100,5550101?body=hi".
     * Encoded on purpose: a decoded "+" would be ambiguous with a form-encoded space.
     */
    fun parse(encodedSchemeSpecificPart: String?): SmsUriTarget {
        if (encodedSchemeSpecificPart.isNullOrBlank()) return SmsUriTarget(emptyList(), null)
        val ssp = encodedSchemeSpecificPart.removePrefix("//")
        val queryStart = queryStart(ssp)
        val recipientPart = if (queryStart >= 0) ssp.substring(0, queryStart) else ssp
        val query = if (queryStart >= 0) ssp.substring(queryStart + 1) else null

        val addresses = recipientPart
            .split(',', ';')
            .map { normalizeAddress(percentDecode(it)) }
            .filter { it.isNotEmpty() }

        val body = query
            ?.split('&')
            ?.firstOrNull { it.startsWith("body=") }
            ?.removePrefix("body=")
            ?.let { percentDecode(it.replace('+', ' ')) }
            ?.takeIf { it.isNotEmpty() }

        return SmsUriTarget(addresses, body)
    }

    /**
     * Where the query begins: at "?", or, in the form some web pages write ("+1555&body=hi"), at
     * the first "&" that is followed by a body parameter.
     */
    private fun queryStart(ssp: String): Int {
        val question = ssp.indexOf('?')
        return if (question >= 0) question else ssp.indexOf("&body=")
    }

    /** Strips visual separators from phone numbers (Persian digits become ASCII); leaves alphanumeric senders alone. */
    fun normalizeAddress(raw: String): String {
        val trimmed = Addresses.asciiDigits(raw.trim())
        if (!phoneLike.matches(trimmed)) return trimmed
        val leadingPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        return if (leadingPlus) "+$digits" else digits
    }

    /** UTF-8 percent decoding that leaves "+" alone. Malformed escapes pass through as-is. */
    fun percentDecode(value: String): String {
        if ('%' !in value) return value
        val out = ByteArrayOutputStream(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '%' && i + 2 < value.length) {
                val hi = Character.digit(value[i + 1], 16)
                val lo = Character.digit(value[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    out.write(hi * 16 + lo)
                    i += 3
                    continue
                }
            }
            val codePoint = value.codePointAt(i)
            val bytes = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8)
            out.write(bytes, 0, bytes.size)
            i += Character.charCount(codePoint)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }
}
