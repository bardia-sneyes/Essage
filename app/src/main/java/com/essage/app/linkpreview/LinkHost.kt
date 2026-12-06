package com.essage.app.linkpreview

import java.net.IDN
import java.net.URI
import java.util.Locale

/**
 * The real site of a link, for the card to show beside the page's own (unchecked) site name, so
 * "PayPal" over "evil.io" is easy to spot. Pure.
 */
object LinkHost {
    /**
     * Second-level names that are part of a country suffix ("co" in "bbc.co.uk"), so the name
     * before them is the one somebody registered. A short list, not the whole public suffix list:
     * an unlisted suffix shows one label too few, which only hides less, never a different site.
     */
    private val secondLevel = setOf("co", "com", "org", "net", "gov", "edu", "ac", "or", "ne", "go", "gob", "mil", "nom", "id", "sch")

    /**
     * What to show for the site of [url]: its registrable domain ("evil.io" for
     * "https://paypal.com.evil.io/login"), in punycode ("xn--...") when a name mixes scripts (a
     * Cyrillic "а" among Latin letters), since that is how lookalike sites are written. An IP address is shown whole.
     * Null when [url] has no host.
     */
    fun display(url: String): String? {
        val host = hostOf(url) ?: return null
        if (isIpAddress(host)) return host
        val domain = registrable(host)
        return try {
            val ascii = IDN.toASCII(domain, IDN.ALLOW_UNASSIGNED)
            val unicode = IDN.toUnicode(ascii, IDN.ALLOW_UNASSIGNED)
            if (unicode.split('.').any(::mixesScripts)) ascii else unicode
        } catch (e: IllegalArgumentException) {
            // Not a valid name (stray bidi marks, an over-long label): show only what is plainly a host.
            domain.map { if (it.code in 0x21..0x7E) it else '?' }.joinToString("")
        }
    }

    internal fun hostOf(url: String): String? {
        val raw = try {
            URI(url).host
        } catch (e: Exception) {
            null
        } ?: url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').takeIf { it.isNotEmpty() }
        return raw?.lowercase(Locale.ROOT)?.trim('.')?.takeIf { it.isNotEmpty() }
    }

    /** "evil.io" for "paypal.com.evil.io"; "bbc.co.uk" for "news.bbc.co.uk". */
    internal fun registrable(host: String): String {
        val labels = host.split('.')
        if (labels.size <= 2) return host
        val tld = labels.last()
        val keep = if (tld.length == 2 && labels[labels.size - 2] in secondLevel) 3 else 2
        return labels.takeLast(keep).joinToString(".")
    }

    private fun isIpAddress(host: String): Boolean =
        host.startsWith("[") || (host.isNotEmpty() && host.all { it.isDigit() || it == '.' })

    /** Letters of two scripts in one label, other than the Latin-with-East-Asian mixes real names use. */
    internal fun mixesScripts(label: String): Boolean {
        val scripts = HashSet<Character.UnicodeScript>()
        var i = 0
        while (i < label.length) {
            val cp = label.codePointAt(i)
            i += Character.charCount(cp)
            val script = Character.UnicodeScript.of(cp)
            if (script == Character.UnicodeScript.COMMON || script == Character.UnicodeScript.INHERITED) continue
            scripts += if (script in eastAsian) Character.UnicodeScript.HAN else script
        }
        return scripts.size > 1 && !(scripts.size == 2 && Character.UnicodeScript.LATIN in scripts && Character.UnicodeScript.HAN in scripts)
    }

    private val eastAsian = setOf(
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.BOPOMOFO,
    )
}
