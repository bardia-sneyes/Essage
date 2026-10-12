package com.essage.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ParticipantKeyTest {

    @Test
    fun `formatting and country prefix do not matter for phone numbers`() {
        val a = ParticipantKey.normalize("+1 (555) 010-0199")
        assertEquals("5550100199", a)
        assertEquals(a, ParticipantKey.normalize("15550100199"))
        assertEquals(a, ParticipantKey.normalize("555.010.0199"))
    }

    @Test
    fun `short codes keep all digits`() {
        assertEquals("12345", ParticipantKey.normalize("12345"))
    }

    @Test
    fun `sender ids and emails are case insensitive and not reduced to digits`() {
        assertEquals("bank-alert", ParticipantKey.normalize(" BANK-Alert "))
        assertEquals("1-800-flowers", ParticipantKey.normalize("1-800-FLOWERS"))
        assertEquals("me@example.com", ParticipantKey.normalize("Me@Example.com"))
    }

    @Test
    fun `key is order independent and de-duplicated`() {
        val key = ParticipantKey.of(listOf("+15550100199", "BANK", "5550100199", "  "))
        assertEquals("5550100199,bank", key)
        assertEquals(key, ParticipantKey.of(listOf("bank", "(555) 010-0199")))
    }

    @Test
    fun `empty input gives empty key`() {
        assertEquals("", ParticipantKey.of(emptyList()))
        assertEquals("", ParticipantKey.normalize("   "))
    }

    @Test
    fun `phone number detection`() {
        assertTrue(ParticipantKey.isPhoneNumber("+44 20 7946 0000"))
        assertTrue(ParticipantKey.isPhoneNumber("12345"))
        assertFalse(ParticipantKey.isPhoneNumber("BANK-ALERT"))
        assertFalse(ParticipantKey.isPhoneNumber("a@b.c"))
        assertFalse(ParticipantKey.isPhoneNumber("+-()"))
        assertFalse(ParticipantKey.isPhoneNumber(""))
    }
}
