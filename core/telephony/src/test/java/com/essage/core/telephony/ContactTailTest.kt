package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactTailTest {
    @Test
    fun formattingDoesNotMatter() {
        assertEquals("5550123", tailOf("+1 (415) 555-0123"))
        assertEquals("5550123", tailOf("4155550123"))
        assertEquals(tailOf("+44 7700 900123"), tailOf("07700900123"))
    }

    @Test
    fun persianDigitsReadAsAscii() {
        assertEquals("1234567", tailOf("۰۹۱۲۱۲۳۴۵۶۷"))
    }

    @Test
    fun shortCodesHaveNoTail() {
        assertNull(tailOf("32665"))
        assertNull(tailOf(""))
    }
}
