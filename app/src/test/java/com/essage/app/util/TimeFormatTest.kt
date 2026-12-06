package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

class TimeFormatTest {
    private val zone = ZoneOffset.UTC
    private val locale = Locale.US
    // Sunday 11 Oct 2026, 15:30 UTC
    private val now = at(2026, 10, 11, 15, 30)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).toInstant(zone).toEpochMilli()

    @Test
    fun todayShowsClock() {
        assertEquals("09:05", TimeFormat.conversationTime(at(2026, 10, 11, 9, 5), now, zone, locale))
    }

    @Test
    fun futureTimestampsShowClock() {
        assertEquals("16:00", TimeFormat.conversationTime(at(2026, 10, 11, 16, 0), now, zone, locale))
    }

    @Test
    fun thisWeekShowsWeekday() {
        assertEquals("Sat", TimeFormat.conversationTime(at(2026, 10, 10, 23, 59), now, zone, locale))
        assertEquals("Mon", TimeFormat.conversationTime(at(2026, 10, 5, 8, 0), now, zone, locale))
    }

    @Test
    fun olderThisYearShowsDayAndMonth() {
        assertEquals("4 Oct", TimeFormat.conversationTime(at(2026, 10, 4, 8, 0), now, zone, locale))
        assertEquals("1 Jan", TimeFormat.conversationTime(at(2026, 1, 1, 0, 0), now, zone, locale))
    }

    @Test
    fun previousYearsIncludeYear() {
        assertEquals("31 Dec 25", TimeFormat.conversationTime(at(2025, 12, 31, 12, 0), now, zone, locale))
    }

    @Test
    fun dayLabels() {
        assertEquals("Today", TimeFormat.dayLabel(at(2026, 10, 11, 0, 1), now, zone, locale))
        assertEquals("Yesterday", TimeFormat.dayLabel(at(2026, 10, 10, 12, 0), now, zone, locale))
        assertEquals("Mon 5 Oct", TimeFormat.dayLabel(at(2026, 10, 5, 12, 0), now, zone, locale))
        assertEquals("3 Mar 2024", TimeFormat.dayLabel(at(2024, 3, 3, 12, 0), now, zone, locale))
    }

    @Test
    fun scheduleLabelFollowsTheTwelveHourSetting() {
        // Newer JDKs put a narrow no-break space before PM.
        fun twelve(millis: Long) = TimeFormat.scheduleLabel(millis, now, zone, locale, is24Hour = false).replace('\u202F', ' ')
        assertEquals("Today 5:30 PM", twelve(at(2026, 10, 11, 17, 30)))
        assertEquals("Tomorrow 9:00 AM", twelve(at(2026, 10, 12, 9, 0)))
        assertEquals("Tomorrow 17:30", TimeFormat.scheduleLabel(at(2026, 10, 12, 17, 30), now, zone, locale, is24Hour = true))
    }

    @Test
    fun clockIs24Hour() {
        assertEquals("23:07", TimeFormat.clock(at(2026, 10, 11, 23, 7), zone))
    }

    @Test
    fun epochDayChangesAtMidnight() {
        val before = TimeFormat.epochDay(at(2026, 10, 10, 23, 59), zone)
        val after = TimeFormat.epochDay(at(2026, 10, 11, 0, 0), zone)
        assertEquals(1L, after - before)
    }
}
