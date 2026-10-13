package com.essage.app.util

import java.net.URI

/** Web links written in a message ("https://…", "www.…"), as the bubbles underline them. Pure. */
object Links {
    private val pattern = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+""")
    private const val TRAILING_PUNCTUATION = ".,;:!?)]}'\""

    /** One link: where it sits in the text and the address it opens (with a scheme). */
    data class Found(val start: Int, val end: Int, val url: String)

    fun find(text: String): List<Found> = pattern.findAll(text).mapNotNull { match ->
        val raw = match.value.trimEnd { it in TRAILING_PUNCTUATION }
        if (raw.isEmpty()) return@mapNotNull null
        val url = if (raw.startsWith("www.", ignoreCase = true)) "https://$raw" else raw
        Found(match.range.first, match.range.first + raw.length, url)
    }.toList()

    /** The first link of [text], or null. */
    fun first(text: String): String? = find(text).firstOrNull()?.url

    /** "example.com" for "https://www.example.com/a?b": what a link card names it by. */
    fun host(url: String): String {
        val host = try {
            URI(url).host
        } catch (e: Exception) {
            null
        } ?: url.substringAfter("://").substringBefore('/').substringBefore('?')
        return host.removePrefix("www.").lowercase()
    }
}
