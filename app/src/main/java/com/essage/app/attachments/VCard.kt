package com.essage.app.attachments

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** A person shared as a contact card: what the bubble shows and "Add to contacts" fills in. */
data class ContactCard(
    val name: String,
    val phones: List<String>,
)

/**
 * vCard 3.0 for outgoing contact cards (text/x-vcard, which every MMS client knows) and a
 * forgiving reader for incoming ones: 2.1 (quoted-printable, CHARSET=), 3.0 and 4.0, folded lines.
 */
object VCard {
    const val MIME = "text/x-vcard"

    /** Builds a vCard 3.0 with the name and every phone number. Lines end in CRLF as the spec asks. */
    fun build(card: ContactCard): String {
        val name = card.name.trim()
        val lines = ArrayList<String>()
        lines += "BEGIN:VCARD"
        lines += "VERSION:3.0"
        lines += "FN:" + escape(name)
        lines += "N:" + structuredName(name)
        distinctNumbers(card.phones).forEachIndexed { index, phone ->
            lines += (if (index == 0) "TEL;TYPE=CELL,PREF:" else "TEL;TYPE=CELL:") + escape(phone)
        }
        lines += "END:VCARD"
        return lines.joinToString("\r\n", postfix = "\r\n")
    }

    /** A file name for the card, e.g. "Mara Okafor.vcf". */
    fun fileName(card: ContactCard): String =
        takeWithoutSplittingPairs(card.name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "contact" }, 60) + ".vcf"

    /** The first [count] chars of [text], backing off one so an emoji's surrogate pair is never cut in half. */
    internal fun takeWithoutSplittingPairs(text: String, count: Int): String {
        if (text.length <= count) return text
        val end = if (count > 0 && Character.isHighSurrogate(text[count - 1]) && Character.isLowSurrogate(text[count])) count - 1 else count
        return text.substring(0, end).trimEnd()
    }

    /**
     * [phones] trimmed and without blanks or repeats, where "+1 (555) 123-0001" and "+15551230001"
     * (also in other scripts' digits) count as the same number; the first spelling is kept.
     */
    fun distinctNumbers(phones: List<String>): List<String> =
        phones.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { numberKey(it) }

    /** Digits only (any script, as ASCII), keeping a leading "+"; the text itself when it has none (e.g. "*123#"). */
    private fun numberKey(phone: String): String {
        val digits = StringBuilder()
        for (c in phone) {
            val d = Character.digit(c, 10)
            if (d >= 0) digits.append(d)
        }
        if (digits.isEmpty()) return phone
        return if (phone.startsWith("+")) "+$digits" else digits.toString()
    }

    /** Reads the first card in [text]; null when there is none or it has neither name nor number. */
    fun parse(text: String): ContactCard? = parseLines(unfold(text.removePrefix("\uFEFF")), raw = false)

    /**
     * Reads the first card in [bytes] as received: each value is decoded in the CHARSET its
     * property names (vCard 2.1), UTF-8 when it names none.
     */
    fun parse(bytes: ByteArray): ContactCard? {
        val bom = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        // Latin-1 maps every byte to one char, so lines can be split first and values decoded later.
        return parseLines(unfold(String(bytes, bom, bytes.size - bom, Charsets.ISO_8859_1)), raw = true)
    }

    /** [raw]: the lines are bytes as Latin-1 chars, not yet decoded text. */
    private fun parseLines(lines: List<String>, raw: Boolean): ContactCard? {
        val begin = lines.indexOfFirst { it.trim().equals("BEGIN:VCARD", ignoreCase = true) }
        if (begin < 0) return null
        var formatted: String? = null
        var structured: String? = null
        var org: String? = null
        val phones = ArrayList<String>()
        for (index in begin + 1 until lines.size) {
            val line = lines[index].trimEnd()
            if (line.equals("END:VCARD", ignoreCase = true)) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val params = line.substring(0, colon).split(';')
            // "item1.TEL" (Apple) -> "TEL"
            val property = params.first().substringAfterLast('.').uppercase()
            // Skip PHOTO and the like before decoding: they can be hundreds of KB of base64.
            if (property != "FN" && property != "N" && property != "ORG" && property != "TEL") continue
            val value = decode(line.substring(colon + 1), params.drop(1), raw)
            when (property) {
                "FN" -> formatted = unescape(value).trim()
                "N" -> structured = joinStructured(value)
                "ORG" -> org = unescape(value.substringBefore(';')).trim()
                "TEL" -> unescape(value).trim().removePrefix("tel:").takeIf { it.isNotEmpty() }?.let { phones += it }
            }
        }
        val name = formatted?.takeIf { it.isNotEmpty() }
            ?: structured?.takeIf { it.isNotEmpty() }
            ?: org?.takeIf { it.isNotEmpty() }
            ?: phones.firstOrNull()
            ?: return null
        return ContactCard(name, distinctNumbers(phones))
    }

    // region Writing

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    /**
     * "Mara J Okafor" -> "Okafor;Mara J;;;": last word as the family name, the rest as given names.
     * Chinese, Japanese and Korean names put the family name first: "山田 太郎" -> "山田;太郎;;;".
     */
    private fun structuredName(name: String): String {
        val words = name.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return escape(name) + ";;;;"
        if (isFamilyNameFirst(name)) return escape(words.first()) + ";" + escape(words.drop(1).joinToString(" ")) + ";;;"
        return escape(words.last()) + ";" + escape(words.dropLast(1).joinToString(" ")) + ";;;"
    }

    /** Whether [text] is written in a script whose names go family name first (Han, kana, Hangul). */
    private fun isFamilyNameFirst(text: String): Boolean = text.codePoints().anyMatch {
        when (Character.UnicodeScript.of(it)) {
            Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> true
            else -> false
        }
    }

    // endregion

    // region Reading

    /**
     * Undoes line folding: a line starting with a space or tab continues the one before. Built
     * in one buffer per logical line, because a folded photo is thousands of lines long.
     */
    private fun unfold(text: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        var open = false
        var softBreak = false
        for (line in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            when {
                // vCard 2.1 quoted-printable soft line break: "=" at the end joins the next line.
                softBreak && open -> {
                    current.setLength(current.length - 1)
                    current.append(line)
                }
                open && (line.startsWith(" ") || line.startsWith("\t")) -> current.append(line, 1, line.length)
                else -> {
                    if (open) out += current.toString()
                    current.setLength(0)
                    current.append(line)
                    open = true
                }
            }
            softBreak = current.endsWith("=") && isQuotedPrintable(current.substring(0, current.indexOf(':').coerceAtLeast(0)))
        }
        if (open) out += current.toString()
        return out
    }

    private fun isQuotedPrintable(head: String) = head.contains("QUOTED-PRINTABLE", ignoreCase = true)

    /** Undoes quoted-printable and applies the property's CHARSET; [raw] values are bytes as Latin-1 chars. */
    private fun decode(value: String, params: List<String>, raw: Boolean): String {
        val qp = params.any { it.equals("ENCODING=QUOTED-PRINTABLE", true) || it.equals("QUOTED-PRINTABLE", true) }
        val charset = params.firstOrNull { it.startsWith("CHARSET=", true) }?.substringAfter('=')?.trim('"')
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.UTF_8
        if (!qp) return if (raw) String(value.toByteArray(Charsets.ISO_8859_1), charset) else value
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '=' && i + 3 <= value.length) {
                val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
                if (hex != null) {
                    out.write(hex)
                    i += 3
                    continue
                }
            }
            if (raw) out.write(c.code) else out.write(c.toString().toByteArray(charset))
            i++
        }
        return String(out.toByteArray(), charset)
    }

    private fun unescape(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                val next = value[i + 1]
                out.append(if (next == 'n' || next == 'N') '\n' else next)
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** "Okafor;Mara;J;Dr.;" -> "Dr. Mara J Okafor", splitting on unescaped semicolons only. */
    private fun joinStructured(value: String): String {
        val parts = ArrayList<String>()
        val current = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '\\' && i + 1 < value.length -> {
                    current.append(c).append(value[i + 1])
                    i++
                }
                c == ';' -> {
                    parts += current.toString()
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        parts += current.toString()
        val field = { index: Int -> unescape(parts.getOrNull(index).orEmpty()).trim() }
        val family = field(0)
        val given = field(1)
        val additional = field(2)
        // Family name first, and no space between the parts, in the scripts that write names that way.
        val core = if (isFamilyNameFirst(family + given)) listOf(family + given + additional) else listOf(given, additional, family)
        return (listOf(field(3)) + core + field(4)).filter { it.isNotEmpty() }.joinToString(" ")
    }

    // endregion
}
