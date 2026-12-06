package com.essage.core.mms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A damaged multipart body keeps what is readable and says so. */
class PartialMultipartTest {
    private val textHeaders = bytes(0x03, 0x83, 0x81, 0xEA) // text/plain; charset=UTF-8
    private val jpegHeaders = bytes(0x9E) // image/jpeg
    private val jpeg = bytes(0xFF, 0xD8, 0xFF, 0xE0, 1, 2, 3, 4, 5, 6)

    private fun retrieve(vararg body: Any): ByteArray =
        bytes(0x8C, 0x84, 0x8D, 0x92, 0x84, 0xA3, *body)

    @Test fun intactBodyIsNotPartial() {
        val conf = MmsPdu.parse(retrieve(0x02, entry(textHeaders, "hi".toByteArray()), entry(jpegHeaders, jpeg))) as RetrieveConf
        assertFalse(conf.partial)
        assertEquals(2, conf.parts.size)
    }

    @Test fun truncatedLastPartIsClamped() {
        val full = retrieve(0x02, entry(textHeaders, "hi".toByteArray()), entry(jpegHeaders, jpeg))
        val conf = MmsPdu.parse(full.copyOf(full.size - 4)) as RetrieveConf
        assertTrue(conf.partial)
        assertEquals("hi", conf.parts[0].text())
        assertEquals("image/jpeg", conf.parts[1].contentType)
        assertArrayEquals(jpeg.copyOf(jpeg.size - 4), conf.parts[1].data)
    }

    @Test fun declaredCountLargerThanPresentKeepsEarlierParts() {
        val conf = MmsPdu.parse(retrieve(0x05, entry(textHeaders, "hi".toByteArray()), entry(jpegHeaders, jpeg))) as RetrieveConf
        assertTrue(conf.partial)
        assertEquals(2, conf.parts.size)
    }

    @Test fun unreadablePartHeaderDoesNotLoseTheNextPart() {
        // 0x1F length-quote then a length far beyond the entry: the content type cannot be read.
        val broken = entry(bytes(0x1F, 0xFF, 0xFF, 0x7F), bytes(9, 9))
        val conf = MmsPdu.parse(retrieve(0x03, entry(textHeaders, "hi".toByteArray()), broken, entry(jpegHeaders, jpeg))) as RetrieveConf
        assertTrue(conf.partial)
        assertEquals(listOf("text/plain", "image/jpeg"), conf.parts.map { it.contentType })
    }

    @Test fun mangledSecondaryHeaderKeepsTheData() {
        // Content-Location (0x8E) with no terminating NUL after the content type.
        val headers = bytes(0x9E, 0x8E, "no-terminator")
        val conf = MmsPdu.parse(retrieve(0x01, entry(headers, jpeg))) as RetrieveConf
        assertTrue(conf.partial)
        assertArrayEquals(jpeg, conf.parts.single().data)
    }

    @Test fun nothingSalvageableStillFails() {
        assertThrows(MmsParseException::class.java) { MmsPdu.parse(retrieve(0x02)) }
    }
}
