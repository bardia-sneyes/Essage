package com.essage.core.mms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class WspTest {
    private fun reader(vararg items: Any) = WspReader(bytes(*items))

    @Test fun uintvarKnownVectors() {
        assertArrayEquals(bytes(0x00), WspWriter().uintvar(0).toByteArray())
        assertArrayEquals(bytes(0x7F), WspWriter().uintvar(127).toByteArray())
        assertArrayEquals(bytes(0x81, 0x00), WspWriter().uintvar(128).toByteArray())
        assertArrayEquals(bytes(0x82, 0x80, 0x00), WspWriter().uintvar(0x8000).toByteArray())
        assertArrayEquals(bytes(0x8F, 0xFF, 0xFF, 0xFF, 0x7F), WspWriter().uintvar(0xFFFF_FFFFL).toByteArray())
        assertEquals(0x8000L, reader(0x82, 0x80, 0x00).readUintvar())
        assertEquals(0xFFFF_FFFFL, reader(0x8F, 0xFF, 0xFF, 0xFF, 0x7F).readUintvar())
    }

    @Test fun uintvarRoundTrip() {
        for (v in listOf(0L, 1L, 127L, 128L, 300L, 16383L, 16384L, 2_097_151L, 2_097_152L, 1L shl 31, 0xFFFF_FFFFL)) {
            val enc = WspWriter().uintvar(v).toByteArray()
            assertEquals(v, WspReader(enc).readUintvar())
            assertArrayEquals(uv(v.toInt().takeIf { v < Int.MAX_VALUE } ?: continue), enc)
        }
    }

    @Test fun uintvarTooLongOrTruncated() {
        assertThrows(MmsParseException::class.java) { reader(0x80, 0x80, 0x80, 0x80, 0x80, 0x01).readUintvar() }
        assertThrows(MmsParseException::class.java) { reader(0x81).readUintvar() }
        assertThrows(MmsParseException::class.java) { reader(0x9F, 0xFF, 0xFF, 0xFF, 0x7F).readUintvar() }
    }

    @Test fun valueLengthShortAndQuoted() {
        assertEquals(5, reader(0x05, 1, 2, 3, 4, 5).readValueLength())
        val big = ByteArray(200)
        assertEquals(200, WspReader(bytes(0x1F, 0x81, 0x48, big)).readValueLength())
        assertArrayEquals(bytes(0x1F, 0x81, 0x48), WspWriter().valueLength(200).toByteArray())
        assertArrayEquals(bytes(0x1E), WspWriter().valueLength(30).toByteArray())
        assertArrayEquals(bytes(0x1F, 0x1F), WspWriter().valueLength(31).toByteArray())
        // Length beyond the available data is rejected.
        assertThrows(MmsParseException::class.java) { reader(0x05, 1, 2).readValueLength() }
        assertThrows(MmsParseException::class.java) { reader(0x20).readValueLength() }
    }

    @Test fun integers() {
        assertEquals(0x12, reader(0x92).readShortInteger())
        assertEquals(0x5F5E1000L, reader(0x04, 0x5F, 0x5E, 0x10, 0x00).readLongInteger())
        assertEquals(5L, reader(0x85).readIntegerValue())
        assertEquals(604800L, reader(0x03, 0x09, 0x3A, 0x80).readIntegerValue())
        assertArrayEquals(bytes(0x03, 0x09, 0x3A, 0x80), WspWriter().longInteger(604800).toByteArray())
        assertArrayEquals(bytes(0x01, 0x00), WspWriter().longInteger(0).toByteArray())
        assertArrayEquals(bytes(0x85), WspWriter().integerValue(5).toByteArray())
        assertArrayEquals(bytes(0x01, 0x80), WspWriter().integerValue(128).toByteArray())
        assertThrows(MmsParseException::class.java) { reader(0x00).readLongInteger() }
        assertThrows(MmsParseException::class.java) { reader(0x09, 1, 2, 3, 4, 5, 6, 7, 8, 9).readLongInteger() }
        assertThrows(MmsParseException::class.java) { reader(0x04, 0x01).readLongInteger() }
        assertThrows(MmsParseException::class.java) { reader(0x12).readShortInteger() }
    }

    @Test fun textStringQuoteHandling() {
        assertEquals("abc", reader("abc", 0).readTextString())
        // Quote (127) prefix is dropped.
        assertEquals("é", reader(0x7F, 0xC3, 0xA9, 0).readTextString())
        // Writer adds the quote only when the first octet has the MSB set.
        assertArrayEquals(bytes(0x7F, 0xC3, 0xA9, 0), WspWriter().textString("é").toByteArray())
        assertArrayEquals(bytes("a", 0xC3, 0xA9, 0), WspWriter().textString("aé").toByteArray())
        assertThrows(MmsParseException::class.java) { reader("abc").readTextString() }
    }

    @Test fun quotedString() {
        assertEquals("<smil>", reader("\"<smil>", 0).readQuotedString())
        assertEquals("<smil>", reader("<smil>", 0).readQuotedString())
        assertArrayEquals(bytes("\"<a>", 0), WspWriter().quotedString("<a>").toByteArray())
    }

    @Test fun textFallsBackToLatin1WhenNotUtf8() {
        assertEquals("café", reader("caf", 0xE9, 0).readTextString())
    }

    @Test fun encodedStringCharsets() {
        // Plain text-string form.
        assertEquals("Hello", reader("Hello", 0).readEncodedString())
        // UTF-8 (106 = 0xEA short-integer).
        assertEquals("Héllo", reader(0x08, 0xEA, "H", 0xC3, 0xA9, "llo", 0).readEncodedString())
        // us-ascii (3).
        assertEquals("abc", reader(0x05, 0x83, "abc", 0).readEncodedString())
        // ISO-8859-1 (4): 0xE9 = é.
        assertEquals("café", reader(0x06, 0x84, "caf", 0xE9, 0).readEncodedString())
        // UTF-8 with Quote prefix because the text starts with a high octet.
        assertEquals("é", reader(0x05, 0xEA, 0x7F, 0xC3, 0xA9, 0).readEncodedString())
        // UTF-16 (1015 = 0x03F7 as Long-integer) with BOM, two-octet NUL terminator.
        assertEquals("Hi", reader(0x0B, 0x02, 0x03, 0xF7, 0xFE, 0xFF, 0x00, 0x48, 0x00, 0x69, 0x00, 0x00).readEncodedString())
        // UTF-16BE (1013 = 0x03F5) with single NUL terminator.
        assertEquals("Hé", reader(0x08, 0x02, 0x03, 0xF5, 0x00, 0x48, 0x00, 0xE9, 0x00).readEncodedString())
        // UTF-16LE (1014 = 0x03F6), text ends in 0x00 octet; single NUL terminator.
        assertEquals("A", reader(0x06, 0x02, 0x03, 0xF6, 0x41, 0x00, 0x00).readEncodedString())
        // Shift_JIS (17 = 0x91): "日本" = 93 FA 96 7B.
        assertEquals("日本", reader(0x06, 0x91, 0x93, 0xFA, 0x96, 0x7B, 0).readEncodedString())
        // Any-charset (0x80) falls back to UTF-8.
        assertEquals("ok", reader(0x04, 0x80, "ok", 0).readEncodedString())
        // Unknown MIBenum falls back to UTF-8/Latin-1 detection.
        assertEquals("ok", reader(0x05, 0x02, 0x7F, 0x00, "ok").readEncodedString())
    }

    @Test fun quoteByteIsStrippedOnlyWhereItIsAQuote() {
        // UTF-16BE text starting with U+7F41: the 0x7F is data (next octet is below 0x80).
        assertEquals("\u7F41", reader(0x07, 0x02, 0x03, 0xF5, 0x7F, 0x41, 0x00, 0x00).readEncodedString())
        // UTF-16BE text starting with U+0141 would not need a Quote, but a quoted high octet is stripped.
        assertEquals("\u8041", reader(0x08, 0x02, 0x03, 0xF5, 0x7F, 0x80, 0x41, 0x00, 0x00).readEncodedString())
        // Single-byte and UTF-8 charsets always drop the Quote.
        assertEquals("\u00e9", reader(0x05, 0xEA, 0x7F, 0xC3, 0xA9, 0).readEncodedString())
        assertEquals("\u00e9", reader(0x04, 0x84, 0x7F, 0xE9, 0).readEncodedString())
    }

    @Test fun encodedStringWriter() {
        assertArrayEquals(bytes("Hi", 0), WspWriter().encodedString("Hi").toByteArray())
        assertArrayEquals(bytes(0x08, 0xEA, "H", 0xC3, 0xA9, "llo", 0), WspWriter().encodedString("Héllo").toByteArray())
        assertArrayEquals(bytes(0x05, 0xEA, 0x7F, 0xC3, 0xA9, 0), WspWriter().encodedString("é").toByteArray())
        val long = "ü".repeat(40)
        val enc = WspWriter().encodedString(long).toByteArray()
        assertEquals(0x1F, enc[0].toInt())
        assertEquals(long, WspReader(enc).readEncodedString())
    }

    @Test fun skipValueGenericRules() {
        val r = reader(0x03, 1, 2, 3, 0x1F, 0x02, 9, 9, "txt", 0, 0x85, 0xAA)
        r.skipValue(); r.skipValue(); r.skipValue(); r.skipValue()
        assertEquals(0xAA, r.readOctet())
    }

    @Test fun charsetParamForms() {
        assertEquals(106, reader(0xEA).readCharset())
        assertEquals(1015, reader(0x02, 0x03, 0xF7).readCharset())
        assertNull(reader(0x80).readCharset())
        assertEquals(106, reader("utf-8", 0).readCharset())
    }
}
