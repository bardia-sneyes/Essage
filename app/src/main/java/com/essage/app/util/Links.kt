package com.essage.app.util

import java.net.URI

/** Web links written in a message ("https://…", "www.…"), as the bubbles underline them. Pure. */
object Links {
    // A link ends at whitespace, quotes, Arabic/Persian punctuation (، ؛ ؟ ۔ « ») and invisible
    // bidi/format marks (ZW*, LRM/RLM, embeddings, isolates, BOM) that Persian text puts around it.
    private val pattern = Regex(
        """(?i)\b(?:https?://|www\.)[^\s<>"\u060C\u061B\u061F\u06D4\u00AB\u00BB\u200B-\u200F\u202A-\u202E\u2066-\u2069\uFEFF]+""",
    )
    private const val TRAILING_PUNCTUATION = ".,;:!?)]}'\"\u2019\u201D\u2026"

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
