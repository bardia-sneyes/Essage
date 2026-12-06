package com.essage.app.conversation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private fun parseAt(now: LocalDateTime, value: String) = DateTimeGuess.parse(value, now)

    @Test
    fun thisWeekendOnASundayIsToday() {
        // 11 Oct 2026 is a Sunday: the weekend is on, not six days away.
        assertEquals(at(10, 11), parse("this weekend"))
        assertEquals(at(10, 17), parse("next weekend"))
    }

    @Test
    fun weekendOnASaturdayIsToday() {
        val saturday = LocalDateTime.of(2026, 10, 10, 10, 0)
        assertEquals(at(10, 10), parseAt(saturday, "this weekend"))
        assertEquals(at(10, 17), parseAt(saturday, "next weekend"))
    }

    @Test
    fun weekendFromMidWeekIsTheComingSaturday() {
        val wednesday = LocalDateTime.of(2026, 10, 14, 10, 0)
        assertEquals(at(10, 17), parseAt(wednesday, "this weekend"))
        assertEquals(at(10, 24), parseAt(wednesday, "next weekend"))
    }

    @Test
    fun twentyNinthOfFebruaryWaitsForALeapYear() {
        // 2026 and 2027 have no 29 February: the next one is in 2028.
        assertEquals(at(2, 29, y = 2028), parse("29 feb"))
        assertEquals(at(2, 29, y = 2028), parseAt(LocalDateTime.of(2027, 5, 1, 9, 0), "feb 29"))
        // Before it in a leap year it is that year, after it the next leap year.
        assertEquals(at(2, 29, y = 2028), parseAt(LocalDateTime.of(2028, 1, 10, 9, 0), "29 february"))
        assertEquals(at(2, 29, y = 2032), parseAt(LocalDateTime.of(2028, 3, 1, 9, 0), "29 february"))
        // A written year is taken as it is, and 2027 has no such day.
        assertEquals(at(2, 29, y = 2028), parse("29 feb 2028"))
        assertNull(parse("29 feb 2027"))
        assertNull(parse("30 feb"))
    }

    @Test
    fun tonightAfterEightIsAllDayInsteadOfAPastTime() {
        assertEquals(at(10, 11, 20), parseAt(LocalDateTime.of(2026, 10, 11, 19, 59), "tonight"))
        val late = LocalDateTime.of(2026, 10, 11, 21, 15)
        assertEquals(at(10, 11), parseAt(late, "tonight"))
        assertEquals(at(10, 11), parseAt(late, "امشب"))
        // An written time still wins.
        assertEquals(at(10, 11, 23), parseAt(late, "tonight 23:00"))
    }

    @Test
    fun monthNamesNeedAWordBoundary() {
        assertNull(parse("12 marching"))
        assertNull(parse("5 mayor"))
        assertNull(parse("3 decide"))
        assertEquals(at(10, 12), parse("12 oct."))
        assertEquals(at(3, 5, y = 2027), parse("5 march"))
        assertEquals(at(9, 5, y = 2027), parse("5 sept"))
        assertEquals(at(10, 12), parse("oct 12"))
        assertNull(parse("octopus 12"))
    }

    @Test
    fun namesTimeOrDate() {
        assertTrue(DateTimeGuess.namesTimeOrDate("tomorrow 17:00"))
        assertTrue(DateTimeGuess.namesTimeOrDate("12 oct"))
        assertTrue(DateTimeGuess.namesTimeOrDate("friday"))
        assertTrue(DateTimeGuess.namesTimeOrDate("پنج شنبه"))
        assertFalse(DateTimeGuess.namesTimeOrDate("today"))
        assertFalse(DateTimeGuess.namesTimeOrDate("tonight"))
        assertFalse(DateTimeGuess.namesTimeOrDate("next week"))
        assertFalse(DateTimeGuess.namesTimeOrDate("فردا صبح"))
    }

    @Test
    fun garbage() {
        assertNull(parse(""))
        assertNull(parse("soon"))
        assertNull(parse("31/02/2026"))
    }
}
