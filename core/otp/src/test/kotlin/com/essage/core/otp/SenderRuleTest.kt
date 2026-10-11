package com.essage.core.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SenderRuleTest {
    private val body = "Order 20481 shipped. Your code is 482913, valid 10 min."

    @Test
    fun numbersListsDigitRunsInReadingOrder() {
        val numbers = OtpDetector.numbers(body)
        assertEquals(listOf("20481", "482913"), numbers.map { it.code })
        assertEquals("482913", body.substring(numbers[1].start, numbers[1].end))
    }

    @Test
    fun numbersReadOtherScriptsAndSkipGluedRuns() {
        assertEquals(listOf("123456"), OtpDetector.numbers("کد ۱۲۳۴۵۶ و ref AB12345").map { it.code })
    }

    @Test
    fun neverFindsNothing() {
        assertNotNull(OtpDetector.detect(body))
        assertNull(OtpDetector.detect(body, "SHOP", SenderOtpRule.Never))
    }

    @Test
    fun pickTakesTheChosenNumberWithFullConfidence() {
        val m = OtpDetector.detect(body, "SHOP", SenderOtpRule.Pick(index = 0, length = 5))!!
        assertEquals("20481", m.code)
        assertEquals(1f, m.confidence)
    }

    @Test
    fun pickFollowsTheLengthWhenTheTemplateMoves() {
        val moved = "Hi 7 people used 5521 today. Code 998877 now"
        val m = OtpDetector.detect(moved, null, SenderOtpRule.Pick(index = 1, length = 6))!!
        assertEquals("998877", m.code)
    }

    @Test
    fun pickWithNothingMatchingFallsBackToHeuristics() {
        val m = OtpDetector.detect(body, null, SenderOtpRule.Pick(index = 3, length = 8))!!
        assertEquals("482913", m.code)
    }

    @Test
    fun noRuleChangesNothing() {
        assertEquals(OtpDetector.detect(body), OtpDetector.detect(body, null, null))
    }
}
