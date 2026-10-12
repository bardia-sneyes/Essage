package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test

class LikePatternTest {
    @Test
    fun plainTextIsUnchanged() {
        assertEquals("hello world", LikePattern.escape("hello world"))
    }

    @Test
    fun wildcardsAreEscaped() {
        assertEquals("50\\% off", LikePattern.escape("50% off"))
        assertEquals("snake\\_case", LikePattern.escape("snake_case"))
    }

    @Test
    fun escapeCharacterIsEscapedFirst() {
        assertEquals("C:\\\\temp", LikePattern.escape("C:\\temp"))
        assertEquals("\\\\\\%", LikePattern.escape("\\%"))
    }

    @Test
    fun containsWrapsInPercent() {
        assertEquals("%a\\_b%", LikePattern.contains("a_b"))
        assertEquals("%%", LikePattern.contains(""))
    }

    @Test
    fun unicodeIsKept() {
        assertEquals("%café ☕%", LikePattern.contains("café ☕"))
    }
}
