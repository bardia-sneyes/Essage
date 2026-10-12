package com.essage.core.mms

import java.util.Locale

/** A parsed Content-Type value with the parameters MMS cares about. */
internal data class ContentTypeValue(
    val mimeType: String,
    val charset: Int? = null,
    val name: String? = null,
    val fileName: String? = null,
    /** multipart/related "type" parameter. */
    val type: String? = null,
    /** multipart/related "start" parameter (raw, typically "<smil>"). */
    val start: String? = null,
)

/** WSP well-known content types (WAP-230 Table 40 / OMNA registry) and parameter codes. */
internal object ContentTypes {
    const val MULTIPART_MIXED = "application/vnd.wap.multipart.mixed"
    const val MULTIPART_RELATED = "application/vnd.wap.multipart.related"
    const val MULTIPART_ALTERNATIVE = "application/vnd.wap.multipart.alternative"
    const val SMIL = "application/smil"
    const val OCTET_STREAM = "application/octet-stream"

    private val wellKnown: Array<String> = arrayOf(
        "*/*", // 0x00
        "text/*",
        "text/html",
        "text/plain",
        "text/x-hdml",
        "text/x-ttml",
        "text/x-vcalendar",
        "text/x-vcard",
        "text/vnd.wap.wml", // 0x08
        "text/vnd.wap.wmlscript",
        "text/vnd.wap.wta-event",
        "multipart/*",
        "multipart/mixed",
        "multipart/form-data",
        "multipart/byterantes", // sic, as registered
        "multipart/alternative",
        "application/*", // 0x10
        "application/java-vm",
        "application/x-www-form-urlencoded",
        "application/x-hdmlc",
        "application/vnd.wap.wmlc",
        "application/vnd.wap.wmlscriptc",
        "application/vnd.wap.wta-eventc",
        "application/vnd.wap.uaprof",
        "application/vnd.wap.wtls-ca-certificate", // 0x18
        "application/vnd.wap.wtls-user-certificate",
        "application/x-x509-ca-cert",
        "application/x-x509-user-cert",
        "image/*",
        "image/gif",
        "image/jpeg",
        "image/tiff",
        "image/png", // 0x20
        "image/vnd.wap.wbmp",
        "application/vnd.wap.multipart.*",
        MULTIPART_MIXED, // 0x23
        "application/vnd.wap.multipart.form-data",
        "application/vnd.wap.multipart.byteranges",
        MULTIPART_ALTERNATIVE, // 0x26
        "application/xml",
        "text/xml", // 0x28
        "application/vnd.wap.wbxml",
        "application/x-x968-cross-cert",
        "application/x-x968-ca-cert",
        "application/x-x968-user-cert",
        "text/vnd.wap.si",
        "application/vnd.wap.sic",
        "text/vnd.wap.sl",
        "application/vnd.wap.slc", // 0x30
        "text/vnd.wap.co",
        "application/vnd.wap.coc",
        MULTIPART_RELATED, // 0x33
        "application/vnd.wap.sia",
        "text/vnd.wap.connectivity-xml",
        "application/vnd.wap.connectivity-wbxml",
        "application/pkcs7-mime",
        "application/vnd.wap.hashed-certificate", // 0x38
        "application/vnd.wap.signed-certificate",
        "application/vnd.wap.cert-response",
        "application/xhtml+xml",
        "application/wml+xml",
        "text/css",
        "application/vnd.wap.mms-message", // 0x3E
        "application/vnd.wap.rollover-certificate",
        "application/vnd.wap.locc+wbxml", // 0x40
        "application/vnd.wap.loc+xml",
        "application/vnd.syncml.dm+wbxml",
        "application/vnd.syncml.dm+xml",
        "application/vnd.syncml.notification",
        "application/vnd.wap.xhtml+xml",
        "application/vnd.wv.csp.cir",
        "application/vnd.oma.dd+xml",
        "application/vnd.oma.drm.message", // 0x48
        "application/vnd.oma.drm.content",
        "application/vnd.oma.drm.rights+xml",
        "application/vnd.oma.drm.rights+wbxml",
        "application/vnd.wv.csp+xml",
        "application/vnd.wv.csp+wbxml",
        "application/vnd.syncml.ds.notification",
        "audio/*",
        "video/*", // 0x50
        "application/vnd.oma.dd2+xml",
        "application/mikey",
    )

    private val codes: Map<String, Int> = wellKnown.withIndex().associate { (i, s) -> s to i }

    fun forCode(code: Int): String? = wellKnown.getOrNull(code)

    fun codeFor(mime: String): Int? = codes[normalize(mime)]

    fun normalize(mime: String): String = mime.trim().lowercase(Locale.ROOT)

    fun isMultipart(mime: String): Boolean {
        val m = normalize(mime)
        return m.startsWith("application/vnd.wap.multipart.") || m.startsWith("multipart/")
    }

    // Well-known parameter assignments (WAP-230 Table 38), without the 0x80 bit.
    const val P_Q = 0x00
    const val P_CHARSET = 0x01
    const val P_LEVEL = 0x02
    const val P_TYPE = 0x03
    const val P_NAME_DEP = 0x05
    const val P_FILENAME_DEP = 0x06
    const val P_TYPE_MULTIPART = 0x09
    const val P_START_DEP = 0x0A
    const val P_START_INFO_DEP = 0x0B
    const val P_NAME = 0x17
    const val P_FILENAME = 0x18
    const val P_START = 0x19
    const val P_START_INFO = 0x1A

    /** Reads a Content-type-value (constrained or general form). */
    fun read(r: WspReader): ContentTypeValue {
        val b = r.peek()
        return when {
            b >= 0x80 -> ContentTypeValue(mediaForCode(r.readShortInteger().toLong()))
            b > 31 -> ContentTypeValue(normalize(r.readTextString()))
            b == 0 -> { r.readOctet(); ContentTypeValue(OCTET_STREAM) }
            else -> readGeneral(r.sub(r.readValueLength()))
        }
    }

    private fun mediaForCode(code: Long): String =
        (if (code in 0..Int.MAX_VALUE.toLong()) forCode(code.toInt()) else null) ?: OCTET_STREAM

    private fun readGeneral(r: WspReader): ContentTypeValue {
        if (!r.hasMore()) return ContentTypeValue(OCTET_STREAM)
        val b = r.peek()
        val mime = if (b >= 0x80 || b <= 30) mediaForCode(r.readIntegerValue()) else normalize(r.readTextString())
        var ct = ContentTypeValue(mime)
        while (r.hasMore()) ct = readParameter(r, ct)
        return ct
    }

    /** Reads one Typed- or Untyped-parameter and folds the interesting ones into [ct]. */
    fun readParameter(r: WspReader, ct: ContentTypeValue): ContentTypeValue {
        val b = r.peek()
        if (b >= 0x80 || b <= 30) {
            val token = r.readIntegerValue()
            return when (token.toInt()) {
                P_CHARSET -> ct.copy(charset = r.readCharset())
                P_TYPE -> ct.copy(type = mediaForCode(r.readIntegerValue()))
                P_TYPE_MULTIPART -> {
                    val t = if (r.peek() >= 0x80) mediaForCode(r.readShortInteger().toLong()) else normalize(r.readTextString())
                    ct.copy(type = t)
                }
                P_NAME_DEP, P_NAME -> ct.copy(name = r.readTextValue())
                P_FILENAME_DEP, P_FILENAME -> ct.copy(fileName = r.readTextValue())
                P_START_DEP, P_START -> ct.copy(start = r.readTextValue())
                else -> { r.skipValue(); ct }
            }
        }
        // Untyped-parameter: Token-text Untyped-value (Integer-value | Text-value).
        val name = r.readTextString().lowercase(Locale.ROOT)
        val v = r.peek()
        val value = when {
            v == 0 -> { r.readOctet(); "" }
            v >= 0x80 || v <= 30 -> r.readIntegerValue().toString()
            else -> r.readTextValue()
        }
        return when (name) {
            "charset" -> ct.copy(charset = value.toIntOrNull() ?: MibCharsets.mibFor(value))
            "type" -> ct.copy(type = normalize(value))
            "name" -> ct.copy(name = value)
            "filename" -> ct.copy(fileName = value)
            "start" -> ct.copy(start = value)
            else -> ct
        }
    }

    /** Writes a Content-type-value, using the constrained form when there are no parameters. */
    fun write(
        w: WspWriter,
        mime: String,
        charset: Int? = null,
        name: String? = null,
        type: String? = null,
        start: String? = null,
    ) {
        val code = codeFor(mime)
        fun WspWriter.media() {
            if (code != null) shortInteger(code) else textString(normalize(mime))
        }
        if (charset == null && name == null && type == null && start == null) {
            w.media()
            return
        }
        w.withLength {
            media()
            if (start != null) { octet(0x80 or P_START_DEP); textString(start) }
            if (type != null) { octet(0x80 or P_TYPE_MULTIPART); textString(type) }
            if (charset != null) { octet(0x80 or P_CHARSET); integerValue(charset.toLong()) }
            if (name != null) { octet(0x80 or P_NAME_DEP); textString(name) }
        }
    }
}
