package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartTextTest {
    private val persian = "سلام دنیا، می‌خواهم"
    private val windows1256 = charset("windows-1256")

    @Test
    fun `declared utf8 is read as utf8`() {
        assertEquals(persian, decodePartText(persian.toByteArray(), MmsTokens.UTF_8))
    }

    @Test
    fun `declared windows-1256 is honoured`() {
        val bytes = "سلام".toByteArray(windows1256)
        assertEquals("سلام", decodePartText(bytes, 2256))
    }

    @Test
    fun `invalid utf8 falls back to windows-1256`() {
        val bytes = "سلام".toByteArray(windows1256)
        assertEquals("سلام", decodePartText(bytes, MmsTokens.UTF_8))
        assertEquals("سلام", decodePartText(bytes))
    }

    @Test
    fun `unknown charset tries utf8 first`() {
        assertEquals(persian, decodePartText(persian.toByteArray(), 0))
    }

    @Test
    fun `ascii label on utf8 bytes is not trusted`() {
        assertEquals(persian, decodePartText(persian.toByteArray(), MmsTokens.US_ASCII))
    }

    @Test
    fun `charset parameter of the content type is used when the column is empty`() {
        val bytes = "é".toByteArray(Charsets.ISO_8859_1)
        assertEquals("é", decodePartText(bytes, 0, "iso-8859-1"))
        assertEquals("é", decodePartText(bytes, 0, "no-such-charset"))
    }

    @Test
    fun `byte order mark is dropped`() {
        assertEquals("hi", decodePartText(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 'h'.code.toByte(), 'i'.code.toByte()), MmsTokens.UTF_8))
    }

    @Test
    fun `mime type is split from parameters`() {
        assertEquals("text/plain", mimeTypeOf("Text/Plain; charset=utf-8"))
        assertEquals("text/plain", mimeTypeOf(" text/plain "))
        assertEquals("", mimeTypeOf(null))
    }

    @Test
    fun `content type parameters are read`() {
        assertEquals("utf-8", contentTypeParameter("text/plain; charset=utf-8", "charset"))
        assertEquals("windows-1256", contentTypeParameter("text/plain;Charset=\"windows-1256\"; x=y", "CHARSET"))
        assertNull(contentTypeParameter("text/plain", "charset"))
        assertNull(contentTypeParameter("text/plain; charset=", "charset"))
    }
}
