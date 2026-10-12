package com.essage.app.conversation

import com.essage.core.data.MUTED_FOREVER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

class MuteDurationTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2026, 10, 11, 15, 30).toInstant(zone).toEpochMilli()
    private val hour = 60L * 60 * 1000

    @Test
    fun durations() {
        assertEquals(now + hour, MuteDuration.OneHour.untilMillis(now))
        assertEquals(now + 8 * hour, MuteDuration.EightHours.untilMillis(now))
        assertEquals(now + 24 * hour, MuteDuration.OneDay.untilMillis(now))
        assertEquals(MUTED_FOREVER, MuteDuration.Always.untilMillis(now))
    }

    @Test
    fun saturatesInsteadOfOverflowing() {
        assertEquals(MUTED_FOREVER, MuteDuration.OneDay.untilMillis(Long.MAX_VALUE - 10))
    }

    @Test
    fun describe() {
        assertNull(MuteDuration.describe(null, now, zone, Locale.US))
        assertNull(MuteDuration.describe(now - 1, now, zone, Locale.US))
        assertEquals("Muted", MuteDuration.describe(MUTED_FOREVER, now, zone, Locale.US))
        assertEquals("Muted until 16:30", MuteDuration.describe(now + hour, now, zone, Locale.US))
        // Sunday 15:30 + 1 day.
        assertEquals("Muted until Mon 15:30", MuteDuration.describe(now + 24 * hour, now, zone, Locale.US))
    }
}
