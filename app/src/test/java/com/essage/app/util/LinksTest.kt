package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class LinksTest {
    @Test
    fun linkEndsAtPersianComma() {
        assertEquals("https://example.ir/pay", Links.first("لینک https://example.ir/pay، سپس"))
    }

    @Test
    fun linkEndsAtBidiMarks() {
        assertEquals("https://example.ir/pay", Links.first("https://example.ir/pay\u200F بزن"))
        assertEquals("https://example.ir/pay", Links.first("\u202Bhttps://example.ir/pay\u202C"))
    }

    @Test
    fun linkEndsAtArabicQuestionMarkAndGuillemet() {
        assertEquals("https://example.ir/a", Links.first("https://example.ir/a؟"))
        assertEquals("https://example.ir/a", Links.first("«https://example.ir/a»"))
    }

    @Test
    fun asciiBehaviourIsUnchanged() {
        val found = Links.find("see www.example.com/a?b=1.")
        assertEquals(1, found.size)
        assertEquals("https://www.example.com/a?b=1", found[0].url)
        assertEquals("see ".length, found[0].start)
        assertEquals("see www.example.com/a?b=1".length, found[0].end)
    }

    @Test
    fun schemeIsLowercased() {
        assertEquals("https://Example.com/Path", Links.first("open HTTPS://Example.com/Path now"))
        assertEquals("https://WWW.example.com", Links.first("WWW.example.com"))
    }

    @Test
    fun arabicSeparatorsAreNotPartOfTheLink() {
        assertEquals("https://example.ir/a", Links.first("https://example.ir/a\u066B"))
        assertEquals("https://example.ir/a", Links.first("https://example.ir/a\u066C\u066C"))
    }
}
