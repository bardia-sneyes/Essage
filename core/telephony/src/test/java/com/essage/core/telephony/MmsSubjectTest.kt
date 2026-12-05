package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test

class MmsSubjectTest {
    private val persian = "سلام دنیا"

    @Test
    fun `written subject is read back`() {
        val stored = encodeMmsSubject(persian)
        assertEquals(persian, decodeMmsSubject(stored, MmsTokens.UTF_8))
    }

    @Test
    fun `platform style subject is decoded by its charset`() {
        val stored = String(persian.toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1)
        assertEquals(persian, decodeMmsSubject(stored, MmsTokens.UTF_8))
    }

    @Test
    fun `plain text from older versions is left alone`() {
        assertEquals(persian, decodeMmsSubject(persian, MmsTokens.UTF_8))
        assertEquals("café", decodeMmsSubject("café", MmsTokens.UTF_8))
        assertEquals("Hello", decodeMmsSubject("Hello", MmsTokens.UTF_8))
    }

    @Test
    fun `latin1 subject and missing values pass through`() {
        assertEquals("café", decodeMmsSubject("café", MmsTokens.ISO_8859_1))
        assertEquals(null, decodeMmsSubject(null, MmsTokens.UTF_8))
    }
}
