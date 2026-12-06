package com.essage.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveConversationTest {
    private val app = Any()
    private val bubble = Any()

    @Test
    fun twoActivitiesShowTwoThreads() {
        ActiveConversation.show(app, 1L)
        ActiveConversation.show(bubble, 2L)
        try {
            assertTrue(ActiveConversation.isVisible(1L))
            assertTrue(ActiveConversation.isVisible(2L))
            // The bubble closing never hides the app's thread.
            ActiveConversation.hide(bubble, 2L)
            assertTrue(ActiveConversation.isVisible(1L))
            assertFalse(ActiveConversation.isVisible(2L))
        } finally {
            ActiveConversation.hide(app, 1L)
            ActiveConversation.hide(bubble, 2L)
        }
        assertFalse(ActiveConversation.isVisible(1L))
    }

    @Test
    fun hidingAnotherThreadOfTheSameOwnerKeepsTheShownOne() {
        ActiveConversation.show(app, 5L)
        try {
            // A screen leaving an old thread after the new one is already shown.
            ActiveConversation.hide(app, 4L)
            assertTrue(ActiveConversation.isVisible(5L))
        } finally {
            ActiveConversation.hide(app, 5L)
        }
    }
}
