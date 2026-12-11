package com.essage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RoutesTest {
    @Test
    fun shortDraftIsKept() {
        assertEquals("hello", Routes.capDraft("hello"))
    }

    @Test
    fun longDraftIsCut() {
        val text = "a".repeat(Routes.MAX_DRAFT_IN_ROUTE * 3)
        assertEquals(Routes.MAX_DRAFT_IN_ROUTE, Routes.capDraft(text).length)
    }

    @Test
    fun cutNeverSplitsASurrogatePair() {
        val text = "a".repeat(Routes.MAX_DRAFT_IN_ROUTE - 1) + "😀" + "tail"
        val capped = Routes.capDraft(text)
        assertFalse(capped.last().isHighSurrogate())
        assertEquals(Routes.MAX_DRAFT_IN_ROUTE - 1, capped.length)
    }

    @Test
    fun onlyTheSpamSectionOpensAThreadWithHiddenTextsShowing() {
        assertEquals("conversation/7", Routes.conversation(7))
        assertEquals("conversation/7?hidden=true", Routes.conversation(7, showHidden = true))
    }
}
