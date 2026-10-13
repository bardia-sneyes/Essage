package com.essage.app.linkpreview

import java.net.URI

/** What a link card shows: the page's title, a line about it and its picture. */
data class LinkPreview(
    val url: String,
    val title: String?,
    val description: String?,
    /** The page's picture as the page names it (absolute); downloaded separately. */
    val imageUrl: String?,
    val siteName: String?,
) {
    /** Worth a card: there is at least a title or a line about the page. */
    val hasContent: Boolean get() = !title.isNullOrBlank() || !description.isNullOrBlank()
}

/** Reads OpenGraph, Twitter card and plain HTML tags out of a page's head. Pure. */
object LinkPreviewParser {
    private val metaTag = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val attribute = Regex("""([a-zA-Z_:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")
    private val titleTag = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
    private val charsetMeta = Regex("""<meta[^>]+charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
    private val numericEntity = Regex("""&#(x[0-9a-fA-F]+|\d+);""")

    private const val MAX_TITLE = 140
    private const val MAX_DESCRIPTION = 220

    fun parse(html: String, pageUrl: String): LinkPreview {
        val metas = HashMap<String, String>()
        for (tag in metaTag.findAll(html)) {
            val attrs = HashMap<String, String>()
            for (a in attribute.findAll(tag.value)) {
                val value = a.groupValues[2].ifEmpty { a.groupValues[3] }.ifEmpty { a.groupValues[4] }
                attrs[a.groupValues[1].lowercase()] = value
            }
            val key = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"])?.lowercase() ?: continue
            val content = attrs["content"] ?: continue
            // The first of each wins, like the big apps.
            metas.putIfAbsent(key, decode(content).trim())
        }
        fun meta(vararg keys: String): String? = keys.firstNotNullOfOrNull { metas[it]?.takeIf(String::isNotBlank) }

        val title = meta("og:title", "twitter:title")
            ?: titleTag.find(html)?.groupValues?.get(1)?.let { decode(it).replace(Regex("\\s+"), " ").trim() }?.takeIf { it.isNotEmpty() }
        val description = meta("og:description", "twitter:description", "description")
        val image = meta("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src")
            ?.let { resolve(pageUrl, it) }
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        return LinkPreview(
            url = pageUrl,
            title = title?.let { clip(it, MAX_TITLE) },
            description = description?.let { clip(it.replace(Regex("\\s+"), " "), MAX_DESCRIPTION) },
            imageUrl = image,
            siteName = meta("og:site_name"),
        )
    }

    /** The charset a page names in its head, if any. */
    fun declaredCharset(head: String): String? = charsetMeta.find(head)?.groupValues?.get(1)

    private fun resolve(base: String, link: String): String? = try {
        URI(base).resolve(link.trim().replace(" ", "%20")).toString()
    } catch (e: Exception) {
        null
    }

    private fun clip(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"

    internal fun decode(text: String): String {
        if ('&' !in text) return text
        val named = text
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        val numbered = numericEntity.replace(named) { m ->
            val v = m.groupValues[1]
            val code = if (v.startsWith("x") || v.startsWith("X")) v.substring(1).toIntOrNull(16) else v.toIntOrNull()
            if (code == null || code !in 1..0x10FFFF) m.value else String(Character.toChars(code))
        }
        // Last, so "&amp;lt;" stays "&lt;".
        return numbered.replace("&amp;", "&")
    }
}
