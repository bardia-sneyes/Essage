package com.essage.core.mms

import java.util.Locale

/** Minimal SMIL presentation builder for outgoing MMS. */
object Smil {
    const val CONTENT_ID = "smil"
    const val CONTENT_LOCATION = "smil.xml"

    private const val SLIDE_DURATION_MS = 5000

    /**
     * Builds the SMIL part (contentId "smil", application/smil, UTF-8) laying out [parts] one per
     * `<par>`: images and video in the "Image" region, text in the "Text" region, audio and other
     * media as non-visual references. Parts are referenced by their contentLocation, assigned via
     * [withLocations] when missing (so send `withLocations(parts)` alongside this SMIL part).
     * Existing SMIL parts in [parts] are ignored.
     */
    fun build(parts: List<MmsPart>): MmsPart {
        val media = withLocations(parts).filterNot { isSmil(it) }
        val sb = StringBuilder()
        sb.append("<smil><head><layout>")
        sb.append("<root-layout width=\"100%\" height=\"100%\"/>")
        sb.append("<region id=\"Image\" left=\"0\" top=\"0\" width=\"100%\" height=\"80%\" fit=\"meet\"/>")
        sb.append("<region id=\"Text\" left=\"0\" top=\"80%\" width=\"100%\" height=\"20%\" fit=\"scroll\"/>")
        sb.append("</layout></head><body>")
        for (p in media) {
            val src = escape(p.contentLocation ?: continue)
            val type = p.contentType.lowercase(Locale.ROOT)
            val element = when {
                type.startsWith("image/") -> "<img src=\"$src\" region=\"Image\"/>"
                type.startsWith("video/") -> "<video src=\"$src\" region=\"Image\"/>"
                type.startsWith("text/") -> "<text src=\"$src\" region=\"Text\"/>"
                type.startsWith("audio/") -> "<audio src=\"$src\"/>"
                else -> "<ref src=\"$src\"/>"
            }
            sb.append("<par dur=\"${SLIDE_DURATION_MS}ms\">").append(element).append("</par>")
        }
        sb.append("</body></smil>")
        return MmsPart(
            contentType = ContentTypes.SMIL,
            data = sb.toString().toByteArray(kotlin.text.Charsets.UTF_8),
            charset = MibCharsets.UTF_8,
            contentId = CONTENT_ID,
            contentLocation = CONTENT_LOCATION,
        )
    }

    /**
     * Returns [parts] with contentLocation (e.g. "image000.jpg", "text000.txt") and contentId
     * filled in when missing. Deterministic: the same input always yields the same names.
     * SMIL parts get "smil.xml" / "smil".
     */
    fun withLocations(parts: List<MmsPart>): List<MmsPart> {
        val used = parts.mapNotNull { it.contentLocation }.toMutableSet()
        val counters = HashMap<String, Int>()
        return parts.map { p ->
            val location = p.contentLocation ?: run {
                if (isSmil(p) && CONTENT_LOCATION !in used) {
                    CONTENT_LOCATION
                } else {
                    val prefix = prefixFor(p.contentType)
                    val ext = extensionFor(p.contentType)
                    var candidate: String
                    do {
                        val n = counters.getOrDefault(prefix, 0)
                        counters[prefix] = n + 1
                        candidate = "%s%03d%s".format(Locale.ROOT, prefix, n, ext)
                    } while (candidate in used)
                    candidate
                }
            }.also { used += it }
            val id = p.contentId ?: if (isSmil(p)) CONTENT_ID else location
            if (location == p.contentLocation && id == p.contentId) p else p.copy(contentLocation = location, contentId = id)
        }
    }

    internal fun isSmil(p: MmsPart): Boolean = p.contentType.trim().equals(ContentTypes.SMIL, ignoreCase = true)

    private fun prefixFor(mime: String): String {
        val t = mime.lowercase(Locale.ROOT)
        return when {
            t.startsWith("image/") -> "image"
            t.startsWith("video/") -> "video"
            t.startsWith("audio/") -> "audio"
            t.startsWith("text/x-vcard") -> "contact"
            t.startsWith("text/x-vcalendar") -> "event"
            t.startsWith("text/") -> "text"
            else -> "file"
        }
    }

    private fun extensionFor(mime: String): String = when (mime.trim().lowercase(Locale.ROOT)) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/gif" -> ".gif"
        "image/webp" -> ".webp"
        "image/bmp", "image/x-ms-bmp" -> ".bmp"
        "image/heic" -> ".heic"
        "image/heif" -> ".heif"
        "image/vnd.wap.wbmp" -> ".wbmp"
        "video/mp4" -> ".mp4"
        "video/3gpp" -> ".3gp"
        "video/3gpp2" -> ".3g2"
        "video/webm" -> ".webm"
        "audio/amr" -> ".amr"
        "audio/mpeg", "audio/mp3" -> ".mp3"
        "audio/mp4", "audio/aac", "audio/x-m4a" -> ".m4a"
        "audio/ogg" -> ".ogg"
        "audio/3gpp" -> ".3gp"
        "text/plain" -> ".txt"
        "text/html" -> ".html"
        "text/x-vcard", "text/vcard" -> ".vcf"
        "text/x-vcalendar", "text/calendar" -> ".vcs"
        "application/pdf" -> ".pdf"
        else -> ""
    }

    private fun escape(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(c)
            }
        }
    }
}
