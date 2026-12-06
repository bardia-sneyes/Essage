package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsUriTest {
    @Test
    fun singleNumber() {
        val target = SmsUri.parse("+15550100")
        assertEquals(listOf("+15550100"), target.addresses)
        assertNull(target.body)
    }

    @Test
    fun encodedSeparatorsAreStripped() {
        assertEquals(listOf("+15550100"), SmsUri.parse("%2B1%20555%200100").addresses)
        assertEquals(listOf("+15550100"), SmsUri.parse("+1%20(555)%20010-0").addresses)
    }

    @Test
    fun plusInAddressIsNotASpace() {
        assertEquals(listOf("+4915112345678"), SmsUri.parse("+4915112345678").addresses)
    }

    @Test
    fun multipleRecipients() {
        assertEquals(listOf("5550100", "5550101"), SmsUri.parse("5550100,5550101").addresses)
        assertEquals(listOf("5550100", "5550101"), SmsUri.parse("5550100;5550101").addresses)
    }

    @Test
    fun bodyQuery() {
        val target = SmsUri.parse("5550100?body=Hello%20there+friend%21")
        assertEquals(listOf("5550100"), target.addresses)
        assertEquals("Hello there friend!", target.body)
    }

    @Test
    fun bodyWithoutRecipient() {
        val target = SmsUri.parse("?body=hi")
        assertTrue(target.addresses.isEmpty())
        assertEquals("hi", target.body)
    }

    @Test
    fun hierarchicalFormAndBlank() {
        assertEquals(listOf("5550100"), SmsUri.parse("//5550100").addresses)
        assertTrue(SmsUri.parse(null).addresses.isEmpty())
        assertTrue(SmsUri.parse("").addresses.isEmpty())
    }

    @Test
    fun alphanumericSendersAreKept() {
        assertEquals(listOf("BANK-ALERT"), SmsUri.parse("BANK-ALERT").addresses)
    }

    @Test
    fun percentDecodeHandlesUtf8AndMalformed() {
        assertEquals("سلام", SmsUri.percentDecode("%D8%B3%D9%84%D8%A7%D9%85"))
        assertEquals("100%", SmsUri.percentDecode("100%"))
        assertEquals("%zz", SmsUri.percentDecode("%zz"))
        assertEquals("a+b", SmsUri.percentDecode("a+b"))
    }

    @Test
    fun persianAndArabicDigitsBecomeAscii() {
        assertEquals("09123456789", SmsUri.normalizeAddress("۰۹۱۲ ۳۴۵ ۶۷۸۹"))
        assertEquals("+989123456789", SmsUri.normalizeAddress("+٩٨٩١٢٣٤٥٦٧٨٩"))
    }

    @Test
    fun bodyAfterAmpersandWithoutQuestionMark() {
        val target = SmsUri.parse("+15550100&body=Hello%20there")
        assertEquals(listOf("+15550100"), target.addresses)
        assertEquals("Hello there", target.body)
    }

    @Test
    fun otherAmpersandsStayInTheAddress() {
        assertEquals(listOf("A&B"), SmsUri.parse("A&B").addresses)
    }

    @Test
    fun persianDigitsInTheUriBecomeAscii() {
        assertEquals(listOf("+989123456789"), SmsUri.parse("+%DB%B9%DB%B8%DB%B9%DB%B1%DB%B2%DB%B3%DB%B4%DB%B5%DB%B6%DB%B7%DB%B8%DB%B9").addresses)
    }
}
