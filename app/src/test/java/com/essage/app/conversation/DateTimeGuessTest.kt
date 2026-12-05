package com.essage.app.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class DateTimeGuessTest {
    // Sunday 11 Oct 2026, 15:30.
    private val now = LocalDateTime.of(2026, 10, 11, 15, 30)

    private fun parse(value: String, dayFirst: Boolean = true) = DateTimeGuess.parse(value, now, dayFirst)

    private fun at(m: Int, d: Int, h: Int? = null, min: Int = 0, y: Int = 2026) =
        GuessedTime(LocalDate.of(y, m, d), h?.let { LocalTime.of(it, min) })

    @Test
    fun relativeDays() {
        assertEquals(at(10, 12, 17), parse("tomorrow 17:00"))
        assertEquals(at(10, 12, 17), parse("17:00 tomorrow"))
        assertEquals(at(10, 11, 20), parse("tonight"))
        assertEquals(at(10, 11), parse("today"))
        assertEquals(at(10, 18), parse("next week"))
        assertNull(parse("yesterday 10:00"))
    }

    @Test
    fun weekdays() {
        assertEquals(at(10, 16, 19, 30), parse("friday 19:30"))
        assertEquals(at(10, 12), parse("next monday"))
        // Sunday said on a Sunday: today while the time is ahead, else next week.
        assertEquals(at(10, 11, 18), parse("sunday 18:00"))
        assertEquals(at(10, 18, 9), parse("sunday 09:00"))
    }

    @Test
    fun calendarDates() {
        assertEquals(at(10, 12), parse("2026-10-12"))
        assertEquals(at(10, 10, y = 2026), parse("october 10, 2026"))
        assertEquals(at(10, 12), parse("12 oct"))
        assertEquals(at(10, 12), parse("oct 12th"))
        // Already past this year: next year.
        assertEquals(at(3, 1, y = 2027), parse("1 march"))
    }

    @Test
    fun numericDatesFollowTheLocaleWhenAmbiguous() {
        assertEquals(at(12, 10, 9, 15), parse("10/12/2026 09:15", dayFirst = true))
        assertEquals(at(10, 12, 9, 15), parse("10/12/2026 09:15", dayFirst = false))
        // 25 can only be a day.
        assertEquals(at(12, 25), parse("25/12", dayFirst = false))
        assertEquals(at(12, 25), parse("12/25", dayFirst = true))
    }

    @Test
    fun timeOnlyMeansNextOccurrence() {
        assertEquals(at(10, 11, 17), parse("17:00"))
        assertEquals(at(10, 12, 9), parse("09:00"))
    }

    @Test
    fun persian() {
        assertEquals(at(10, 12, 17), parse("فردا 17:00"))
        assertEquals(at(10, 15, 20, 30), parse("پنجشنبه 20:30"))
        assertEquals(at(10, 11, 20), parse("امشب"))
        // Solar Hijri dates and Persian month names are not placed: the chip copies instead.
        assertNull(parse("1403/05/12-14:22"))
        assertNull(parse("12 مهر"))
        // A time beside a day that can't be placed is not a time-only value.
        assertNull(parse("12 مهر 17:00"))
        assertNull(parse("هفته بعد 17:00"))
        assertEquals(at(10, 11, 17), parse("عصر 17:00"))
        assertEquals(at(10, 11, 17), parse("at 17:00"))
    }

    @Test
    fun allDayWithoutTime() {
        assertTrue(parse("2026-10-12")!!.allDay)
        assertEquals(LocalDateTime.of(2026, 10, 12, 17, 0), parse("tomorrow 17:00")!!.toLocalDateTime())
    }

    @Test
    fun garbage() {
        assertNull(parse(""))
        assertNull(parse("soon"))
        assertNull(parse("31/02/2026"))
    }
}
