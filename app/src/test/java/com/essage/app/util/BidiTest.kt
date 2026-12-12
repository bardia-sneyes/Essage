package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.Bidi
import java.util.Locale

class BidiTest {
    private val persian = Locale.forLanguageTag("fa")

    @Test
    fun aPersianSizeStaysWithItsUnitAfterALatinWord() {
        val line = factLine("PDF", "۱۸۰ کیلوبایت", locale = persian)
        val bidi = Bidi(line, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
        assertEquals("the line runs right to left", 1, bidi.baseLevel)
        assertEquals("the number is not part of the Latin run", 2, bidi.getLevelAt(line.indexOf('۱')))
        assertEquals("nor what is between them", 1, bidi.getLevelAt(line.indexOf('·')))
    }

    @Test
    fun englishIsLeftAsItIs() {
        assertEquals("PDF · 180 KB", factLine("PDF", "180 KB", locale = Locale.US))
        assertEquals("PDF", factLine("PDF", null, locale = Locale.US))
    }
}
