package com.essage.app.brands

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Made-up senders. The script that builds the list has the same rule and the same cases. */
class BrandSenderTest {
    private fun same(expected: String, vararg written: String) = written.forEach { assertEquals(it, expected, BrandSender.canonical(it)) }

    @Test
    fun oneLineHoweverItIsWritten() = same("700012", "+98700012", "98700012", "0098700012", "700012", "0700012", "۹۸۷۰۰۰۱۲", "+98 7000 12")

    @Test
    fun shortCodesKeepTheirDigits() {
        same("4321", "4321", "+984321")
        same("9843", "9843")
    }

    @Test
    fun numbersFromAbroadNeverMatchALocalLine() {
        same("+15550100", "+15550100", "0015550100")
        assertNotEquals(BrandSender.canonical("15550100"), BrandSender.canonical("+15550100"))
    }

    @Test
    fun namesIgnoreCaseAndSpaces() {
        same("example bank", " Example  Bank ", "EXAMPLE BANK")
        same("example.co", "EXAMPLE.CO")
    }

    @Test
    fun onlyTheWholeSenderMatches() {
        assertNotEquals(BrandSender.canonical("700012"), BrandSender.canonical("98912700012"))
        assertNotEquals(BrandSender.canonical("example bank"), BrandSender.canonical("example bank2"))
    }
}
