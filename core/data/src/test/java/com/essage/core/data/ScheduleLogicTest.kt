package com.essage.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ScheduleLogicTest {
    private val hour = 60L * 60 * 1000

    @Test
    fun `future message waits for its time`() {
        assertEquals(FireDecision.Wait(10_000), ScheduleLogic.decide(10_000, nowMillis = 0))
    }

    @Test
    fun `slightly early alarm counts as due`() {
        assertEquals(FireDecision.SendNow, ScheduleLogic.decide(10_000, nowMillis = 9_500))
    }

    @Test
    fun `overdue after boot is sent once it is within the lateness limit`() {
        val sendAt = 1_000_000L
        assertEquals(FireDecision.SendNow, ScheduleLogic.decide(sendAt, sendAt))
        assertEquals(FireDecision.SendNow, ScheduleLogic.decide(sendAt, sendAt + 3 * hour))
        assertEquals(FireDecision.SendNow, ScheduleLogic.decide(sendAt, sendAt + 24 * hour))
    }

    @Test
    fun `far overdue is missed instead of sent`() {
        val sendAt = 1_000_000L
        assertEquals(FireDecision.Missed, ScheduleLogic.decide(sendAt, sendAt + 24 * hour + 1))
        assertEquals(FireDecision.SendNow, ScheduleLogic.decide(sendAt, sendAt + 2 * hour, maxLatenessMillis = 2 * hour))
    }

    @Test
    fun `next alarm is the earliest pending time`() {
        assertEquals(5L, ScheduleLogic.nextAlarm(listOf(9L, 5L, 7L)))
        assertNull(ScheduleLogic.nextAlarm(emptyList()))
    }

    @Test
    fun `wall clock to instant uses the zone`() {
        val local = LocalDateTime.of(2026, 1, 15, 9, 0)
        val paris = ScheduleLogic.toEpochMillis(local, ZoneId.of("Europe/Paris"))
        val utc = ScheduleLogic.toEpochMillis(local, ZoneId.of("UTC"))
        assertEquals(-1 * hour, paris - utc)
    }

    @Test
    fun `time in a DST gap moves forward`() {
        // 2026-03-29 02:30 does not exist in Paris (clocks jump 02:00 -> 03:00).
        val gap = ScheduleLogic.toEpochMillis(LocalDateTime.of(2026, 3, 29, 2, 30), ZoneId.of("Europe/Paris"))
        val after = ScheduleLogic.toEpochMillis(LocalDateTime.of(2026, 3, 29, 3, 30), ZoneId.of("Europe/Paris"))
        assertEquals(after, gap)
    }

    @Test
    fun `ambiguous autumn time uses the earlier offset`() {
        val zone = ZoneId.of("Europe/Paris")
        // 2026-10-25 02:30 happens twice; the first one is at +02:00 = 00:30 UTC.
        val millis = ScheduleLogic.toEpochMillis(LocalDateTime.of(2026, 10, 25, 2, 30), zone)
        assertEquals(ScheduleLogic.toEpochMillis(LocalDateTime.of(2026, 10, 25, 0, 30), ZoneId.of("UTC")), millis)
    }

    @Test
    fun `validate refuses the past`() {
        assertTrue(ScheduleLogic.validate(10, 9))
        assertFalse(ScheduleLogic.validate(9, 9))
    }
}
