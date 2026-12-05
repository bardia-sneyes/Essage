package com.essage.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressesTest {
    @Test
    fun sameNumberDifferentFormatting() {
        assertTrue(Addresses.same("+15550100", "+1 (555) 0100"))
        assertTrue(Addresses.same("+33612345678", "0612345678"))
    }

    @Test
    fun differentNumbers() {
        assertFalse(Addresses.same("+33612345678", "+33612345679"))
        // Short codes must match exactly; their last digits mean nothing on their own.
        assertFalse(Addresses.same("36105", "136105"))
    }

    @Test
    fun alphanumericSendersIgnoreCaseOnly() {
        assertTrue(Addresses.same("BANK", "bank"))
        assertFalse(Addresses.same("BANK1", "1"))
    }

    @Test
    fun persianDigitsMatchAscii() {
        assertTrue(Addresses.same("۰۹۱۲۳۴۵۶۷۸۹", "09123456789"))
        assertTrue(Addresses.same("+۹۸ ۹۱۲ ۳۴۵ ۶۷۸۹", "09123456789"))
        assertFalse(Addresses.same("۰۹۱۲۳۴۵۶۷۸۹", "09123456780"))
    }
}
