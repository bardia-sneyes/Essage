package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsCounterTest {
    @Test
    fun emptyIsZeroSegments() {
        assertEquals(0, SmsCounter.count("").segments)
    }

    @Test
    fun gsmSingleSegment() {
        val count = SmsCounter.count("a".repeat(160))
        assertEquals(1, count.segments)
        assertEquals(0, count.remaining)
        assertFalse(count.unicode)
    }

    @Test
    fun gsmSplitsAt153() {
        val count = SmsCounter.count("a".repeat(161))
        assertEquals(2, count.segments)
        assertEquals(306 - 161, count.remaining)
    }

    @Test
    fun extensionCharactersCountDouble() {
        assertEquals(160 - 2, SmsCounter.count("€").remaining)
    }

    @Test
    fun unicodeUses70And67() {
        val one = SmsCounter.count("سلام")
        assertTrue(one.unicode)
        assertEquals(66, one.remaining)
        assertEquals(2, SmsCounter.count("ж".repeat(71)).segments)
    }
}
