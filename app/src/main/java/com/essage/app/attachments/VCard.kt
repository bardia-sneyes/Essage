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
        card.phones.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEachIndexed { index, phone ->
            lines += (if (index == 0) "TEL;TYPE=CELL,PREF:" else "TEL;TYPE=CELL:") + escape(phone)
        }
        lines += "END:VCARD"
        return lines.joinToString("\r\n", postfix = "\r\n")
    }

    /** A file name for the card, e.g. "Mara Okafor.vcf". */
    fun fileName(card: ContactCard): String =
        (card.name.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "contact" }).take(60) + ".vcf"

    /** Reads the first card in [text]; null when there is none or it has neither name nor number. */
    fun parse(text: String): ContactCard? {
        val lines = unfold(text)
        val begin = lines.indexOfFirst { it.trim().equals("BEGIN:VCARD", ignoreCase = true) }
        if (begin < 0) return null
        var formatted: String? = null
        var structured: String? = null
        var org: String? = null
        val phones = ArrayList<String>()
        for (raw in lines.drop(begin + 1)) {
            val line = raw.trimEnd()
            if (line.equals("END:VCARD", ignoreCase = true)) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val head = line.substring(0, colon)
            val params = head.split(';')
            // "item1.TEL" (Apple) -> "TEL"
            val property = params.first().substringAfterLast('.').uppercase()
            val value = decode(line.substring(colon + 1), params.drop(1))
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
        return ContactCard(name, phones.distinct())
    }

    // region Writing

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")

    /** "Mara J Okafor" -> "Okafor;Mara J;;;": last word as the family name, the rest as given names. */
    private fun structuredName(name: String): String {
        val words = name.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return escape(name) + ";;;;"
        return escape(words.last()) + ";" + escape(words.dropLast(1).joinToString(" ")) + ";;;"
    }

    // endregion

    // region Reading

    /** Undoes line folding: a line starting with a space or tab continues the one before. */
    private fun unfold(text: String): List<String> {
        val out = ArrayList<String>()
        val raw = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        var softBreak = false
        for (line in raw) {
            when {
                // vCard 2.1 quoted-printable soft line break: "=" at the end joins the next line.
                softBreak && out.isNotEmpty() -> out[out.lastIndex] = out.last().dropLast(1) + line
                (line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty() ->
                    out[out.lastIndex] = out.last() + line.substring(1)
                else -> out += line
            }
            val last = out.lastOrNull().orEmpty()
            softBreak = last.endsWith("=") && isQuotedPrintable(last.substringBefore(':', ""))
        }
        return out
    }

    private fun isQuotedPrintable(head: String) = head.contains("QUOTED-PRINTABLE", ignoreCase = true)

    private fun decode(value: String, params: List<String>): String {
        val qp = params.any { it.equals("ENCODING=QUOTED-PRINTABLE", true) || it.equals("QUOTED-PRINTABLE", true) }
        if (!qp) return value
        val charset = params.firstOrNull { it.startsWith("CHARSET=", true) }?.substringAfter('=')
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.UTF_8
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
            out.write(c.toString().toByteArray(charset))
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
        return listOf(field(3), field(1), field(2), field(0), field(4)).filter { it.isNotEmpty() }.joinToString(" ")
    }

    // endregion
}
