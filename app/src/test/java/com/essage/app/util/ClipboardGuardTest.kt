package com.essage.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardGuardTest {
    @Test
    fun readableClipboardStillHoldingTheCodeIsCleared() {
        assertTrue(ClipboardGuard.shouldClear("482913", "482913", replacedSince = false))
    }

    @Test
    fun readableClipboardWithSomethingElseIsKept() {
        assertFalse(ClipboardGuard.shouldClear("grocery list", "482913", replacedSince = false))
        // Even if the listener missed the change.
        assertFalse(ClipboardGuard.shouldClear("grocery list", "482913", replacedSince = true))
    }

    @Test
    fun hiddenClipboardIsClearedOnlyIfNothingWasCopiedSince() {
        assertTrue(ClipboardGuard.shouldClear(null, "482913", replacedSince = false))
        assertFalse(ClipboardGuard.shouldClear(null, "482913", replacedSince = true))
    }
}
