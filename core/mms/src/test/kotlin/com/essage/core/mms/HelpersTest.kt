package com.essage.core.mms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelpersTest {

    @Test fun normalizeAddresses() {
        assertEquals("+15550100", MmsAddresses.normalize("+15550100/TYPE=PLMN"))
        assertEquals("+15550100", MmsAddresses.normalize(" +15550100/type=plmn "))
        assertEquals("10.0.0.1", MmsAddresses.normalize("10.0.0.1/TYPE=IPv4"))
        assertEquals("alice@example.com", MmsAddresses.normalize("alice@example.com"))
        assertEquals("12345", MmsAddresses.normalize("12345"))
    }

    @Test fun toPduAddresses() {
        assertEquals("+15550100/TYPE=PLMN", MmsAddresses.toPdu("+15550100"))
        assertEquals("+15550100/TYPE=PLMN", MmsAddresses.toPdu("+1 (555) 010-0100".replace("010-0100", "0100")))
        assertEquals("5550100/TYPE=PLMN", MmsAddresses.toPdu("555-0100"))
        assertEquals("alice@example.com", MmsAddresses.toPdu("alice@example.com"))
        // Idempotent.
        assertEquals("+15550100/TYPE=PLMN", MmsAddresses.toPdu("+15550100/TYPE=PLMN"))
        assertEquals("+15550100", MmsAddresses.normalize(MmsAddresses.toPdu("+15550100")))
    }

    @Test fun toPduNormalisesUnicodeDigitsAndInvisibleMarks() {
        // Persian digits, Arabic-Indic digits, NBSP, bidi marks and ZWNJ.
        assertEquals("+989121234567/TYPE=PLMN", MmsAddresses.toPdu("+\u06F9\u06F8\u06F9\u06F1\u06F2\u06F1\u06F2\u06F3\u06F4\u06F5\u06F6\u06F7"))
        assertEquals("+15550100/TYPE=PLMN", MmsAddresses.toPdu("\u202A+1\u00A0555\u200C0100\u202C"))
        assertEquals("0912/TYPE=PLMN", MmsAddresses.toPdu("\u0660\u0669\u0661\u0662"))
        assertEquals("+15550100/TYPE=PLMN", MmsAddresses.toPdu("+15550100/TYPE=PLMN\u200E"))
    }

    @Test fun mibCharsets() {
        assertEquals(Charsets.UTF_8, MibCharsets.forMib(106))
        assertEquals(Charsets.US_ASCII, MibCharsets.forMib(3))
        assertEquals(Charsets.ISO_8859_1, MibCharsets.forMib(4))
        assertEquals(Charsets.UTF_16, MibCharsets.forMib(1015))
        assertEquals(Charsets.UTF_16BE, MibCharsets.forMib(1013))
        assertEquals(Charsets.UTF_16LE, MibCharsets.forMib(1014))
        assertEquals("ISO-8859-2", MibCharsets.forMib(5)?.name())
        assertEquals("Shift_JIS", MibCharsets.forMib(17)?.name())
        assertEquals("Big5", MibCharsets.forMib(2026)?.name())
        assertEquals("windows-1252", MibCharsets.forMib(2252)?.name())
        assertNull(MibCharsets.forMib(0))
        assertNull(MibCharsets.forMib(99999))
        assertEquals(106, MibCharsets.mibFor("utf-8"))
        assertEquals(106, MibCharsets.mibFor("UTF8"))
        assertEquals(4, MibCharsets.mibFor("latin1"))
        assertEquals(1015, MibCharsets.mibFor("UTF-16"))
        assertNull(MibCharsets.mibFor("no-such-charset"))
    }

    @Test fun partText() {
        assertEquals("héllo", MmsPart("text/plain", "héllo".toByteArray()).text())
        assertEquals("héllo", MmsPart("TEXT/plain", "héllo".toByteArray(Charsets.ISO_8859_1), charset = 4).text())
        assertEquals("hi", MmsPart("text/plain", "hi".toByteArray(Charsets.UTF_16), charset = 1015).text())
        assertEquals("ok", MmsPart("text/plain", "ok".toByteArray(), charset = 12345).text())
        assertNull(MmsPart("image/png", byteArrayOf(1)).text())
        assertNull(MmsPart("application/smil", "<smil/>".toByteArray()).text())
    }

    @Test fun partEqualityComparesContent() {
        val a = MmsPart("image/png", byteArrayOf(1, 2, 3), contentId = "a")
        val b = MmsPart("image/png", byteArrayOf(1, 2, 3), contentId = "a")
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, b.copy(data = byteArrayOf(1, 2, 4)))
        assertNotEquals(a, b.copy(contentId = "b"))
        assertTrue(a.toString().contains("3 bytes"))
    }

    @Test fun withLocationsAssignsDeterministicNames() {
        val parts = listOf(
            MmsPart("image/jpeg", byteArrayOf(1)),
            MmsPart("text/plain", byteArrayOf(2)),
            MmsPart("image/png", byteArrayOf(3)),
            MmsPart("video/mp4", byteArrayOf(4), contentLocation = "clip.mp4"),
            MmsPart("audio/amr", byteArrayOf(5), contentId = "voice"),
            MmsPart("application/pdf", byteArrayOf(6)),
            MmsPart("text/plain", byteArrayOf(7), contentLocation = "text001.txt"),
            MmsPart("text/plain", byteArrayOf(8)),
        )
        val out = Smil.withLocations(parts)
        assertEquals(
            listOf("image000.jpg", "text000.txt", "image001.png", "clip.mp4", "audio000.amr", "file000.pdf", "text001.txt", "text002.txt"),
            out.map { it.contentLocation },
        )
        assertEquals(
            listOf("image000.jpg", "text000.txt", "image001.png", "clip.mp4", "voice", "file000.pdf", "text001.txt", "text002.txt"),
            out.map { it.contentId },
        )
        assertEquals(out, Smil.withLocations(parts))
        assertEquals(out, Smil.withLocations(out))
    }

    @Test fun smilBuild() {
        val parts = listOf(
            MmsPart("image/jpeg", byteArrayOf(1)),
            MmsPart("text/plain", "hi".toByteArray()),
            MmsPart("video/mp4", byteArrayOf(2), contentLocation = "a&b.mp4"),
            MmsPart("audio/amr", byteArrayOf(3)),
        )
        val smil = Smil.build(parts)
        assertEquals("application/smil", smil.contentType)
        assertEquals("smil", smil.contentId)
        assertEquals("smil.xml", smil.contentLocation)
        assertEquals(106, smil.charset)
        val xml = String(smil.data, Charsets.UTF_8)
        assertTrue(xml.startsWith("<smil>"))
        assertTrue(xml.endsWith("</smil>"))
        assertTrue(xml.contains("<region id=\"Image\""))
        assertTrue(xml.contains("<region id=\"Text\""))
        assertTrue(xml.contains("<par dur=\"5000ms\"><img src=\"image000.jpg\" region=\"Image\"/></par>"))
        assertTrue(xml.contains("<text src=\"text000.txt\" region=\"Text\"/>"))
        assertTrue(xml.contains("<video src=\"a&amp;b.mp4\" region=\"Image\"/>"))
        assertTrue(xml.contains("<audio src=\"audio000.amr\"/>"))
        assertEquals(4, Regex("<par ").findAll(xml).count())
        // SMIL parts in the input are not laid out.
        assertFalse(String(Smil.build(parts + smil).data).contains("smil.xml"))
    }
}
