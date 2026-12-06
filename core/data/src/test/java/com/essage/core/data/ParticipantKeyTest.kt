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

    @Test
    fun `persian and arabic digits key like ascii digits`() {
        val ascii = ParticipantKey.normalize("+989121234567")
        assertEquals("9121234567", ascii)
        assertEquals(ascii, ParticipantKey.normalize("+۹۸۹۱۲۱۲۳۴۵۶۷"))
        assertEquals(ascii, ParticipantKey.normalize("+٩٨٩١٢١٢٣٤٥٦٧"))
        assertEquals("9121234567", ParticipantKey.normalize("۰۹۱۲ ۱۲۳ ۴۵۶۷"))
        assertEquals("12345", ParticipantKey.normalize("۱۲۳۴۵"))
        assertEquals(ParticipantKey.of(listOf("09121234567", "5550100199")), ParticipantKey.of(listOf("۰۹۱۲۱۲۳۴۵۶۷", "٥٥٥٠١٠٠١٩٩")))
    }

    @Test
    fun `eastern digits are phone digits and sender ids stay sender ids`() {
        assertTrue(ParticipantKey.isPhoneNumber("+۹۸ ۹۱۲ ۱۲۳ ۴۵۶۷"))
        assertTrue(ParticipantKey.isPhoneNumber("٠٩١٢"))
        assertFalse(ParticipantKey.isPhoneNumber("بانک۱۲۳"))
        assertEquals("bank1", ParticipantKey.normalize("BANK۱"))
    }

    @Test
    fun `country prefix needs an international marker and more than ten digits`() {
        assertEquals("1", ParticipantKey.countryPrefix("+1 (555) 010-0199"))
        assertEquals("44", ParticipantKey.countryPrefix("0044 20 7946 0000"))
        assertEquals("98", ParticipantKey.countryPrefix("+۹۸ ۹۱۲ ۱۲۳ ۴۵۶۷"))
        assertEquals("", ParticipantKey.countryPrefix("5550100199"))
        assertEquals("", ParticipantKey.countryPrefix("15550100199"))
        assertEquals("", ParticipantKey.countryPrefix("+1 555 0100"))
        assertEquals("", ParticipantKey.countryPrefix("BANK-ALERT"))
    }

    @Test
    fun `same last digits under different country codes are different people`() {
        assertFalse(ParticipantKey.sameCountry("+1 555 010 0199", "+44 555 010 0199"))
        assertFalse(ParticipantKey.sameCountry("001 555 010 0199", "+44 555 010 0199"))
        assertTrue(ParticipantKey.sameCountry("+1 555 010 0199", "+1 (555) 010-0199"))
        assertTrue(ParticipantKey.sameCountry("+1 555 010 0199", "001 555 010 0199"))
        // A side without a country code gives nothing to compare.
        assertTrue(ParticipantKey.sameCountry("+1 555 010 0199", "(555) 010-0199"))
        assertTrue(ParticipantKey.sameCountry("5550100199", "+44 555 010 0199"))
        // A trunk zero after the code does not make it another country.
        assertTrue(ParticipantKey.sameCountry("+44 (0) 7911 123 456", "+44 7911 123 456"))
    }
}
