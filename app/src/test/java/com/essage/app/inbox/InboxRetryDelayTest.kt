package com.essage.app.inbox

import org.junit.Assert.assertEquals
import org.junit.Test

class InboxRetryDelayTest {
    @Test
    fun doublesFromOneSecondAndStopsAtThirty() {
        assertEquals(1_000L, retryDelayMillis(0))
        assertEquals(2_000L, retryDelayMillis(1))
        assertEquals(16_000L, retryDelayMillis(4))
        assertEquals(30_000L, retryDelayMillis(5))
        assertEquals(30_000L, retryDelayMillis(1_000))
    }
}
