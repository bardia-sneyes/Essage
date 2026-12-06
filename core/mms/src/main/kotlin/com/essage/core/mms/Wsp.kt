package com.essage.core.mms

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * Bounds-checked cursor over WSP-encoded bytes (WAP-230 section 8.4). Every failure is an
 * [MmsParseException]; no length read from the input is trusted before it is checked against
 * the bytes actually remaining.
 */
internal class WspReader(
    private val buf: ByteArray,
    start: Int = 0,
    private val end: Int = buf.size,
) {
    var pos: Int = start
        private set

    val remaining: Int get() = end - pos

    fun hasMore(): Boolean = pos < end

    private fun need(n: Int, what: String) {
        if (n < 0 || n > end - pos) {
            throw MmsParseException("Truncated $what at offset $pos (need $n, have ${end - pos})")
        }
    }

    fun peek(): Int {
        need(1, "octet")
        return buf[pos].toInt() and 0xFF
    }

    fun readOctet(): Int {
        need(1, "octet")
        return buf[pos++].toInt() and 0xFF
    }

    fun readBytes(n: Int): ByteArray {
        need(n, "data")
        val out = buf.copyOfRange(pos, pos + n)
        pos += n
        return out
    }

    fun readRest(): ByteArray = readBytes(remaining)

    fun skip(n: Int) {
        need(n, "data")
        pos += n
    }

    /** A reader over the next [n] bytes; this reader advances past them. */
    fun sub(n: Int): WspReader {
        need(n, "value")
        val r = WspReader(buf, pos, pos + n)
        pos += n
        return r
    }

    /** Uintvar: 7 bits per octet, MSB set on all but the last octet; at most 5 octets (32 bits). */
    fun readUintvar(): Long {
        var value = 0L
        for (i in 0 until 5) {
            val b = readOctet()
            value = (value shl 7) or (b and 0x7F).toLong()
            if (b and 0x80 == 0) {
                if (value > 0xFFFF_FFFFL) throw MmsParseException("Uintvar overflow at offset $pos")
                return value
            }
        }
        throw MmsParseException("Uintvar longer than 5 octets at offset $pos")
    }

    /** A uintvar used as a byte count; validated against the remaining input. */
    fun readUintvarLength(): Int {
        val v = readUintvar()
        if (v > remaining) throw MmsParseException("Length $v exceeds remaining ${remaining} at offset $pos")
        return v.toInt()
    }

    /** Value-length: Short-length (0..30) or Length-quote (31) followed by a uintvar. */
    fun readValueLength(): Int {
        val b = readOctet()
        val len = when {
            b <= 30 -> b.toLong()
            b == LENGTH_QUOTE -> readUintvar()
            else -> throw MmsParseException("Expected value-length, got 0x%02x at offset %d".format(b, pos - 1))
        }
        if (len > remaining) throw MmsParseException("Value-length $len exceeds remaining $remaining")
        return len.toInt()
    }

    /** Short-integer: one octet with the MSB set; returns the 7-bit value. */
    fun readShortInteger(): Int {
        val b = readOctet()
        if (b and 0x80 == 0) throw MmsParseException("Expected short-integer at offset ${pos - 1}")
        return b and 0x7F
    }

    /** Long-integer: Short-length (1..30) followed by that many big-endian octets (max 8 here). */
    fun readLongInteger(): Long {
        val len = readOctet()
        if (len == 0 || len > 30) throw MmsParseException("Bad long-integer length $len at offset ${pos - 1}")
        if (len > 8) throw MmsParseException("Long-integer of $len octets is too large")
        need(len, "long-integer")
        var v = 0L
        repeat(len) { v = (v shl 8) or readOctet().toLong() }
        return v
    }

    /** Integer-value: Short-integer or Long-integer. */
    fun readIntegerValue(): Long {
        val b = peek()
        return if (b and 0x80 != 0) readShortInteger().toLong() else readLongInteger()
    }

    /** Raw bytes of a Text-string / Token-text up to (not including) the NUL; strips a leading Quote (127). */
    fun readTextBytes(): ByteArray {
        var i = pos
        while (i < end && buf[i] != 0.toByte()) i++
        if (i >= end) throw MmsParseException("Unterminated text-string at offset $pos")
        var from = pos
        if (from < i && (buf[from].toInt() and 0xFF) == QUOTE) from++
        val out = buf.copyOfRange(from, i)
        pos = i + 1
        return out
    }

    fun readTextString(): String = decodeText(readTextBytes())

    /** Quoted-string (or a plain text-string): a leading '"' is dropped. */
    fun readQuotedString(): String {
        val s = readTextString()
        return if (s.startsWith("\"")) s.substring(1).removeSuffix("\"") else s
    }

    /** Text-value: No-value (0x00) | Token-text | Quoted-string. */
    fun readTextValue(): String = readQuotedString()

    /** Encoded-string-value: Text-string | Value-length Char-set Text-string. */
    fun readEncodedString(): String {
        val b = peek()
        if (b > 31) return readTextString()
        val r = sub(readValueLength())
        if (!r.hasMore()) return ""
        val mib = r.readCharset()
        var bytes = r.readRest()
        if (hasQuotePrefix(bytes, mib)) bytes = bytes.copyOfRange(1, bytes.size)
        bytes = stripTerminator(bytes, mib)
        val cs = mib?.let { MibCharsets.forMib(it) }
        return if (cs == null) decodeText(bytes) else String(bytes, cs)
    }

    /**
     * A leading 0x7F is the Quote octet only when the text really started with a high octet. In a
     * single-byte or UTF-8 charset 0x7F (DEL) never begins text, so it is always a Quote; in 16/32-bit
     * charsets it can be the high byte of a character (U+7Fxx), so it counts only when followed by an octet >= 0x80.
     */
    private fun hasQuotePrefix(bytes: ByteArray, mib: Int?): Boolean {
        if (bytes.isEmpty() || (bytes[0].toInt() and 0xFF) != QUOTE) return false
        val wide = mib != null && (MibCharsets.isWide(mib) || MibCharsets.isUtf32(mib))
        return !wide || (bytes.size > 1 && (bytes[1].toInt() and 0xFF) >= 0x80)
    }

    /** Well-known-charset (Any-charset or Integer-value), tolerating a textual charset name. Null = any/unknown. */
    fun readCharset(): Int? {
        val b = peek()
        return if (b >= 0x80 || b <= 30) {
            val v = readIntegerValue()
            if (v == 0L || v > Int.MAX_VALUE) null else v.toInt()
        } else {
            MibCharsets.mibFor(readTextString())
        }
    }

    /**
     * Skips one header/parameter value using the generic WSP value rules:
     * 0..30 short-length + data, 31 uintvar length + data, 32..127 text, 128..255 one octet.
     */
    fun skipValue() {
        val b = peek()
        when {
            b <= 30 -> { readOctet(); skip(b) }
            b == LENGTH_QUOTE -> { readOctet(); skip(readUintvarLength()) }
            b < 0x80 -> readTextBytes()
            else -> readOctet()
        }
    }

    private fun stripTerminator(bytes: ByteArray, mib: Int?): ByteArray {
        if (bytes.isEmpty()) return bytes
        return when {
            mib != null && MibCharsets.isWide(mib) -> {
                when {
                    bytes.size % 2 == 1 && bytes.last() == 0.toByte() -> bytes.copyOf(bytes.size - 1)
                    bytes.size >= 2 && bytes[bytes.size - 1] == 0.toByte() && bytes[bytes.size - 2] == 0.toByte() ->
                        bytes.copyOf(bytes.size - 2)
                    else -> bytes
                }
            }
            mib != null && MibCharsets.isUtf32(mib) -> {
                val extra = bytes.size % 4
                if (extra != 0) bytes.copyOf(bytes.size - extra)
                else if (bytes.size >= 4 && bytes.takeLast(4).all { it == 0.toByte() }) bytes.copyOf(bytes.size - 4)
                else bytes
            }
            else -> {
                var n = bytes.size
                while (n > 0 && bytes[n - 1] == 0.toByte()) n--
                if (n == bytes.size) bytes else bytes.copyOf(n)
            }
        }
    }

    companion object {
        const val LENGTH_QUOTE = 31
        const val QUOTE = 127

        /** UTF-8 when valid, otherwise ISO-8859-1 (never throws). */
        fun decodeText(bytes: ByteArray): String = try {
            kotlin.text.Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: CharacterCodingException) {
            String(bytes, kotlin.text.Charsets.ISO_8859_1)
        }
    }
}

/** Hands back its own buffer instead of a copy when the capacity it was given was exact. */
private class ExactStream(capacity: Int) : ByteArrayOutputStream(capacity) {
    @Synchronized
    override fun toByteArray(): ByteArray = if (count == buf.size) buf else super.toByteArray()
}

/**
 * Builder for WSP-encoded values. [initialCapacity] pre-sizes the buffer; when it equals the final
 * size, [toByteArray] returns the buffer itself, so a large body is copied only once.
 */
internal class WspWriter(initialCapacity: Int = 32) {
    private val out = ExactStream(initialCapacity)

    val size: Int get() = out.size()

    fun toByteArray(): ByteArray = out.toByteArray()

    fun octet(b: Int): WspWriter = apply { out.write(b and 0xFF) }

    fun bytes(b: ByteArray): WspWriter = apply { out.write(b, 0, b.size) }

    fun uintvar(value: Long): WspWriter = apply {
        require(value in 0..0xFFFF_FFFFL) { "uintvar out of range: $value" }
        var shift = 28
        while (shift > 0 && (value ushr shift) == 0L) shift -= 7
        while (shift > 0) {
            octet((((value ushr shift) and 0x7F) or 0x80).toInt())
            shift -= 7
        }
        octet((value and 0x7F).toInt())
    }

    fun valueLength(len: Int): WspWriter = apply {
        if (len <= 30) octet(len) else { octet(WspReader.LENGTH_QUOTE); uintvar(len.toLong()) }
    }

    fun shortInteger(v: Int): WspWriter = apply {
        require(v in 0..127) { "short-integer out of range: $v" }
        octet(v or 0x80)
    }

    fun longInteger(v: Long): WspWriter = apply {
        require(v >= 0) { "long-integer must be non-negative: $v" }
        var n = 1
        while (n < 8 && (v ushr (8 * n)) != 0L) n++
        octet(n)
        for (i in n - 1 downTo 0) octet(((v ushr (8 * i)) and 0xFF).toInt())
    }

    fun integerValue(v: Long): WspWriter = apply {
        if (v in 0..127) shortInteger(v.toInt()) else longInteger(v)
    }

    /** Text-string with a Quote prefix when the first octet has its MSB set. */
    fun textString(s: String): WspWriter = apply { textBytes(s.toByteArray(kotlin.text.Charsets.UTF_8)) }

    fun textBytes(b: ByteArray): WspWriter = apply {
        if (b.isNotEmpty() && (b[0].toInt() and 0x80) != 0) octet(WspReader.QUOTE)
        bytes(b)
        octet(0)
    }

    /** Quoted-string: '"' TEXT NUL. */
    fun quotedString(s: String): WspWriter = apply {
        octet('"'.code)
        bytes(s.toByteArray(kotlin.text.Charsets.UTF_8))
        octet(0)
    }

    /** Encoded-string-value: plain text when ASCII, else Value-length UTF-8(106) Text-string. */
    fun encodedString(s: String): WspWriter = apply {
        if (s.all { it.code in 1..127 }) {
            textString(s)
        } else {
            withLength {
                integerValue(MibCharsets.UTF_8.toLong())
                textString(s)
            }
        }
    }

    /** Writes Value-length followed by whatever [block] writes. */
    fun withLength(block: WspWriter.() -> Unit): WspWriter = apply {
        val inner = WspWriter().apply(block).toByteArray()
        valueLength(inner.size)
        bytes(inner)
    }
}
