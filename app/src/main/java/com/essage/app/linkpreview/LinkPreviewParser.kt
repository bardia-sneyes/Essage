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
    // Tags are cut out by hand, not by regex: a page of unterminated tags made the old regexes
    // rescan to the end of the input from every start, which is quadratic.
    private val charsetValue = Regex("""charset\s*=\s*["']?([\w-]+)""", RegexOption.IGNORE_CASE)
    private val entity = Regex("""&(#[xX][0-9a-fA-F]{1,8}|#\d{1,8}|[a-zA-Z][a-zA-Z0-9]{1,31});""")
    private val whitespace = Regex("\\s+")
    private val bidiControls = Regex("[\u202A-\u202E\u2066-\u2069]")

    private val namedEntities = mapOf(
        "amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ",
        "lsquo" to "\u2018", "rsquo" to "\u2019", "sbquo" to "\u201A",
        "ldquo" to "\u201C", "rdquo" to "\u201D", "bdquo" to "\u201E",
        "ndash" to "\u2013", "mdash" to "\u2014", "hellip" to "\u2026", "bull" to "\u2022",
        "middot" to "\u00B7", "laquo" to "\u00AB", "raquo" to "\u00BB",
        "lsaquo" to "\u2039", "rsaquo" to "\u203A", "prime" to "\u2032", "Prime" to "\u2033",
        "copy" to "\u00A9", "reg" to "\u00AE", "trade" to "\u2122",
        "euro" to "\u20AC", "pound" to "\u00A3", "yen" to "\u00A5", "cent" to "\u00A2",
        "deg" to "\u00B0", "plusmn" to "\u00B1", "times" to "\u00D7", "divide" to "\u00F7",
        "sect" to "\u00A7", "para" to "\u00B6", "larr" to "\u2190", "rarr" to "\u2192",
        "ensp" to " ", "emsp" to " ", "thinsp" to " ", "shy" to "",
        "iexcl" to "\u00A1", "iquest" to "\u00BF", "szlig" to "\u00DF",
        "agrave" to "\u00E0", "aacute" to "\u00E1", "acirc" to "\u00E2", "atilde" to "\u00E3",
        "auml" to "\u00E4", "aring" to "\u00E5", "aelig" to "\u00E6", "ccedil" to "\u00E7",
        "egrave" to "\u00E8", "eacute" to "\u00E9", "ecirc" to "\u00EA", "euml" to "\u00EB",
        "igrave" to "\u00EC", "iacute" to "\u00ED", "icirc" to "\u00EE", "iuml" to "\u00EF",
        "ntilde" to "\u00F1", "ograve" to "\u00F2", "oacute" to "\u00F3", "ocirc" to "\u00F4",
        "otilde" to "\u00F5", "ouml" to "\u00F6", "oslash" to "\u00F8",
        "ugrave" to "\u00F9", "uacute" to "\u00FA", "ucirc" to "\u00FB", "uuml" to "\u00FC",
        "yacute" to "\u00FD", "yuml" to "\u00FF",
        "Agrave" to "\u00C0", "Aacute" to "\u00C1", "Acirc" to "\u00C2", "Atilde" to "\u00C3",
        "Auml" to "\u00C4", "Aring" to "\u00C5", "AElig" to "\u00C6", "Ccedil" to "\u00C7",
        "Egrave" to "\u00C8", "Eacute" to "\u00C9", "Ecirc" to "\u00CA", "Euml" to "\u00CB",
        "Iacute" to "\u00CD", "Ntilde" to "\u00D1", "Oacute" to "\u00D3", "Ouml" to "\u00D6",
        "Oslash" to "\u00D8", "Uacute" to "\u00DA", "Uuml" to "\u00DC",
    )

    private const val MAX_TITLE = 140
    private const val MAX_DESCRIPTION = 220
    private const val MAX_SITE_NAME = 60

    fun parse(html: String, pageUrl: String): LinkPreview {
        val metas = HashMap<String, String>()
        forEachMetaTag(html) { attrs ->
            val key = (attrs["property"] ?: attrs["name"] ?: attrs["itemprop"])?.lowercase() ?: return@forEachMetaTag true
            val content = attrs["content"] ?: return@forEachMetaTag true
            // The first of each wins, like the big apps.
            metas.putIfAbsent(key, decode(content).trim())
            true
        }
        fun meta(vararg keys: String): String? = keys.firstNotNullOfOrNull { metas[it]?.takeIf(String::isNotBlank) }

        val title = meta("og:title", "twitter:title")
            ?: titleText(html)?.let { decode(it).replace(whitespace, " ").trim() }?.takeIf { it.isNotEmpty() }
        val description = meta("og:description", "twitter:description", "description")
        val image = meta("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src")
            ?.let { resolve(pageUrl, it) }
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        return LinkPreview(
            url = pageUrl,
            title = title?.let { clip(it, MAX_TITLE) },
            description = description?.let { clip(it.replace(whitespace, " "), MAX_DESCRIPTION) },
            imageUrl = image,
            siteName = meta("og:site_name")?.let { clip(it.replace(whitespace, " "), MAX_SITE_NAME) }?.takeIf { it.isNotBlank() },
        )
    }

    /** The charset a page names in its head, if any. */
    fun declaredCharset(head: String): String? {
        var found: String? = null
        forEachMetaTag(head) { attrs ->
            // trimEnd: an unquoted `charset=utf-8/>` keeps its slash.
            found = attrs["charset"]?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '-' } }
                ?: attrs["content"]?.let { charsetValue.find(it)?.groupValues?.get(1) }
            found == null
        }
        return found
    }

    /**
     * Calls [onTag] with the attributes (lowercase names, first of each wins) of every `<meta>` tag, until it
     * returns false. One pass, no backtracking; quotes are respected so a `>` inside a value doesn't end the tag.
     * A tag that never ends stops the scan, since nothing after it can be told apart from its text.
     */
    private fun forEachMetaTag(html: String, onTag: (Map<String, String>) -> Boolean) {
        var from = 0
        while (true) {
            val start = html.indexOf("<meta", from, ignoreCase = true)
            if (start < 0) return
            var i = start + 5
            if (i < html.length && !html[i].isWhitespace() && html[i] != '/' && html[i] != '>') {
                from = i
                continue
            }
            val attrs = HashMap<String, String>()
            var closed = false
            while (i < html.length) {
                val c = html[i]
                if (c == '>') {
                    closed = true
                    i++
                    break
                }
                if (c.isWhitespace() || c == '/') {
                    i++
                    continue
                }
                val nameStart = i
                while (i < html.length && !html[i].isWhitespace() && html[i] != '=' && html[i] != '>' && html[i] != '/') i++
                val name = html.substring(nameStart, i).lowercase()
                while (i < html.length && html[i].isWhitespace()) i++
                var value = ""
                if (i < html.length && html[i] == '=') {
                    i++
                    while (i < html.length && html[i].isWhitespace()) i++
                    if (i < html.length && (html[i] == '"' || html[i] == '\'')) {
                        val end = html.indexOf(html[i], i + 1)
                        if (end < 0) return
                        value = html.substring(i + 1, end)
                        i = end + 1
                    } else {
                        val valueStart = i
                        while (i < html.length && !html[i].isWhitespace() && html[i] != '>') i++
                        value = html.substring(valueStart, i)
                    }
                }
                attrs.putIfAbsent(name, value)
            }
            if (!closed) return
            if (!onTag(attrs)) return
            from = i
        }
    }

    /** The raw text between `<title>` and `</title>`, or null if the page has no closed title. */
    private fun titleText(html: String): String? {
        var from = 0
        while (true) {
            val open = html.indexOf("<title", from, ignoreCase = true)
            if (open < 0) return null
            val after = open + 6
            if (after < html.length && !html[after].isWhitespace() && html[after] != '>' && html[after] != '/') {
                from = after
                continue
            }
            val tagEnd = html.indexOf('>', after)
            if (tagEnd < 0) return null
            val close = html.indexOf("</title", tagEnd + 1, ignoreCase = true)
            return if (close < 0) null else html.substring(tagEnd + 1, close)
        }
    }

    private fun resolve(base: String, link: String): String? = try {
        URI(base).resolve(link.trim().replace(" ", "%20")).toString()
    } catch (e: Exception) {
        null
    }

    /**
     * Removes the bidi embedding, override and isolate marks (U+202A..202E, U+2066..2069) from page text:
     * a page could use them to make its title read as something else, or to bend the text around it.
     */
    fun stripBidi(text: String): String = bidiControls.replace(text, "")

    /** [text] without bidi marks, cut to at most [max] code points (an ellipsis counts as one), never inside a surrogate pair. */
    internal fun clip(text: String, max: Int): String {
        val clean = stripBidi(text)
        if (clean.codePointCount(0, clean.length) <= max) return clean
        return clean.substring(0, clean.offsetByCodePoints(0, max - 1)).trimEnd() + "…"
    }

    internal fun decode(text: String): String {
        if ('&' !in text) return text
        // One pass, so "&amp;lt;" stays "&lt;".
        return entity.replace(text) { m ->
            val v = m.groupValues[1]
            if (v.startsWith("#")) {
                val code = if (v.length > 1 && (v[1] == 'x' || v[1] == 'X')) v.substring(2).toIntOrNull(16) else v.substring(1).toIntOrNull()
                if (code == null || code !in 1..0x10FFFF) m.value else String(Character.toChars(code))
            } else {
                namedEntities[v] ?: m.value
            }
        }
    }
}
