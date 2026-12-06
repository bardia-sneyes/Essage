package com.essage.app.conversation

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** A point in time read from a message: a date, and a time of day when one was written. */
data class GuessedTime(val date: LocalDate, val time: LocalTime?) {
    val allDay: Boolean get() = time == null
    fun toLocalDateTime(): LocalDateTime = date.atTime(time ?: LocalTime.MIDNIGHT)
}

/**
 * Best-effort reading of the normalised `DateTime` values core:intelligence extracts
 * ("tomorrow 17:00", "friday 19:30", "12 oct", "2026-10-12", "10/12/2026 09:15", "فردا 17:00")
 * into a calendar date. Anything it can't place (Persian calendar dates, "yesterday", vague
 * phrases, a time next to a day it can't read) returns null, and the UI falls back to copying
 * the text. Pure; "now" is passed in.
 */
object DateTimeGuess {

    private val TIME = Regex("(?<![0-9])([01]?\\d|2[0-3]):([0-5]\\d)(?![0-9])")
    private val ISO = Regex("(?<![0-9])(\\d{4})[-/.](\\d{1,2})[-/.](\\d{1,2})(?![0-9])")
    private val NUMERIC_YEAR = Regex("(?<![0-9])(\\d{1,2})[-/.](\\d{1,2})[-/.](\\d{2}|\\d{4})(?![0-9])")
    private val NUMERIC = Regex("(?<![0-9])(\\d{1,2})/(\\d{1,2})(?![0-9/])")

    /** Words that may sit beside a bare clock time without naming a day ("at 17:00", "عصر 17:00"). */
    private val TIME_FILLER = Regex("\\b(at|on|by|around)\\b|ساعت|صبح|ظهر|عصر|شب")

    private val MONTHS = listOf(
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec",
    )
    private const val MONTH_WORD = "(january|february|march|april|may|june|july|august|september|october|" +
        "november|december|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec)(?![a-z])\\.?"
    private val DAY_MONTH = Regex("(?<![0-9])(\\d{1,2})(?:st|nd|rd|th)?(?: of)? $MONTH_WORD(?:,? (\\d{4}))?")
    private val MONTH_DAY = Regex("$MONTH_WORD (\\d{1,2})(?:st|nd|rd|th)?(?![0-9])(?:,? (\\d{4}))?")

    private val WEEKDAYS: List<Pair<String, DayOfWeek>> = listOf(
        "monday" to DayOfWeek.MONDAY,
        "tuesday" to DayOfWeek.TUESDAY,
        "wednesday" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY,
        "friday" to DayOfWeek.FRIDAY,
        "saturday" to DayOfWeek.SATURDAY,
        "sunday" to DayOfWeek.SUNDAY,
        // Persian, compared with spaces and ZWNJ removed; longest first ("شنبه" ends the others).
        "چهارشنبه" to DayOfWeek.WEDNESDAY,
        "پنجشنبه" to DayOfWeek.THURSDAY,
        "یکشنبه" to DayOfWeek.SUNDAY,
        "دوشنبه" to DayOfWeek.MONDAY,
        "سهشنبه" to DayOfWeek.TUESDAY,
        "شنبه" to DayOfWeek.SATURDAY,
        "جمعه" to DayOfWeek.FRIDAY,
    )

    /**
     * Whether a `DateTime` value names a clock time or a date (digits, or a weekday), not only a
     * vague relative word like "today" or "next week", which is not worth a calendar event.
     */
    fun namesTimeOrDate(value: String): Boolean {
        if (value.any { it.isDigit() }) return true
        val compact = value.lowercase().replace(" ", "").replace("\u200c", "")
        return WEEKDAYS.any { (name, _) -> compact.contains(name) }
    }

    /**
     * @param dayFirst how to read an ambiguous "05/06": day first (most of the world) or month
     *  first (US). Unambiguous ones (13/06, 06/13) are read the only way they can be.
     */
    fun parse(value: String, now: LocalDateTime, dayFirst: Boolean = true): GuessedTime? {
        val text = value.lowercase().replace('‌', ' ').replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return null
        val today = now.toLocalDate()

        // Dates first, so a "2026-10-12" is not mistaken for anything else.
        var rest = text
        var date: LocalDate? = null
        var defaultTime: LocalTime? = null

        ISO.find(rest)?.let { m ->
            val (y, mo, d) = m.destructured
            if (y.toInt() < 1700) return null // Solar Hijri (Persian) calendar: not placeable here.
            date = dateOf(y.toInt(), mo.toInt(), d.toInt()) ?: return null
            rest = rest.removeRange(m.range)
        }
        if (date == null) {
            NUMERIC_YEAR.find(rest)?.let { m ->
                val (a, b, y) = m.destructured
                val year = if (y.length == 2) 2000 + y.toInt() else y.toInt()
                if (year < 1700) return null
                date = dayMonth(a.toInt(), b.toInt(), dayFirst)?.let { (d, mo) -> dateOf(year, mo, d) } ?: return null
                rest = rest.removeRange(m.range)
            }
        }
        // Times next, so "17:00" is not read as a d/m date.
        var time: LocalTime? = null
        TIME.find(rest)?.let { m ->
            time = LocalTime.of(m.groupValues[1].toInt(), m.groupValues[2].toInt())
            rest = rest.removeRange(m.range)
        }
        if (date == null) {
            NUMERIC.find(rest)?.let { m ->
                val (d, mo) = dayMonth(m.groupValues[1].toInt(), m.groupValues[2].toInt(), dayFirst) ?: return null
                date = upcoming(d, mo, today) ?: return null
            }
        }
        if (date == null) {
            val dm = DAY_MONTH.find(rest)
            val md = MONTH_DAY.find(rest)
            when {
                dm != null -> date = textDate(dm.groupValues[1], dm.groupValues[2], dm.groupValues[3], today) ?: return null
                md != null -> date = textDate(md.groupValues[2], md.groupValues[1], md.groupValues[3], today) ?: return null
            }
        }
        if (date == null) {
            val relative = relativeDay(rest, today, now.toLocalTime())
            if (relative == Relative.Unplaceable) return null
            if (relative is Relative.Day) {
                date = relative.date
                defaultTime = relative.defaultTime
            }
        }
        if (date == null) {
            val compact = rest.replace(" ", "")
            val weekday = WEEKDAYS.firstOrNull { (name, _) -> compact.contains(name) }?.second
            if (weekday != null) {
                val next = "next " in rest
                date = weekdayDate(weekday, today, now.toLocalTime(), time, next)
            }
        }

        val resolvedTime = time ?: defaultTime
        val resolvedDate = date ?: when {
            // Only a time: the next time the clock shows it. Words left over (a Persian month,
            // "هفته بعد") name a day that was not placed, so guessing today or tomorrow would be wrong.
            resolvedTime != null -> when {
                rest.replace(TIME_FILLER, " ").any { it.isLetter() } -> return null
                resolvedTime.isAfter(now.toLocalTime()) -> today
                else -> today.plusDays(1)
            }
            else -> return null
        }
        return GuessedTime(resolvedDate, resolvedTime)
    }

    private sealed interface Relative {
        data object None : Relative
        data object Unplaceable : Relative
        data class Day(val date: LocalDate, val defaultTime: LocalTime? = null) : Relative
    }

    private fun relativeDay(text: String, today: LocalDate, nowTime: LocalTime): Relative {
        val compact = text.replace(" ", "")
        return when {
            "yesterday" in text || "دیروز" in compact -> Relative.Unplaceable
            "پسفردا" in compact -> Relative.Day(today.plusDays(2))
            "tomorrow" in text || "tmrw" in text || Regex("\\btmr\\b").containsMatchIn(text) ||
                "فردا" in compact || "غدا" in compact || "غدًا" in compact -> Relative.Day(today.plusDays(1), partOfDay(compact))
            // Said after 20:00 the evening is already on: the default time would be past, so it is all-day.
            "tonight" in text || "امشب" in compact ->
                Relative.Day(today, LocalTime.of(20, 0).takeIf { nowTime.isBefore(it) })
            "this morning" in text -> Relative.Day(today, LocalTime.of(9, 0))
            "this afternoon" in text -> Relative.Day(today, LocalTime.of(15, 0))
            "this evening" in text -> Relative.Day(today, LocalTime.of(19, 0))
            "this weekend" in text -> Relative.Day(if (today.dayOfWeek == DayOfWeek.SUNDAY) today else weekendStart(today))
            "next weekend" in text -> Relative.Day(weekendStart(today).plusWeeks(1))
            "next week" in text -> Relative.Day(today.plusWeeks(1))
            "next month" in text -> Relative.Day(today.plusMonths(1).withDayOfMonth(1))
            "today" in text || "امروز" in compact || "اليوم" in compact -> Relative.Day(today, partOfDay(compact))
            else -> Relative.None
        }
    }

    /** The Saturday of the weekend that [today] is in or ahead of; a Sunday belongs to the Saturday before it. */
    private fun weekendStart(today: LocalDate): LocalDate =
        if (today.dayOfWeek == DayOfWeek.SUNDAY) today.minusDays(1) else today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))

    /** Persian part-of-day words that the extractor leaves without a clock time. */
    private fun partOfDay(compact: String): LocalTime? = when {
        compact.endsWith("صبح") -> LocalTime.of(9, 0)
        compact.endsWith("ظهر") -> LocalTime.of(12, 0)
        compact.endsWith("عصر") -> LocalTime.of(17, 0)
        compact.endsWith("شب") -> LocalTime.of(20, 0)
        else -> null
    }

    private fun weekdayDate(day: DayOfWeek, today: LocalDate, nowTime: LocalTime, time: LocalTime?, next: Boolean): LocalDate {
        if (next) return today.with(TemporalAdjusters.next(day))
        // "Friday" said on a Friday means today if the time is still ahead, else next week.
        if (today.dayOfWeek == day && (time == null || time.isAfter(nowTime))) return today
        return today.with(TemporalAdjusters.next(day))
    }

    private fun textDate(day: String, month: String, year: String, today: LocalDate): LocalDate? {
        val m = MONTHS.indexOfFirst { month.startsWith(it) } + 1
        if (m == 0) return null
        val d = day.toIntOrNull() ?: return null
        return if (year.isNotEmpty()) dateOf(year.toInt(), m, d) else upcoming(d, m, today)
    }

    /** (day, month) from two numbers, or null when neither reading is a valid date. */
    private fun dayMonth(a: Int, b: Int, dayFirst: Boolean): Pair<Int, Int>? = when {
        a > 12 && b in 1..12 -> a to b
        b > 12 && a in 1..12 -> b to a
        a in 1..12 && b in 1..12 -> if (dayFirst) a to b else b to a
        else -> null
    }

    /** That day this year, or the next year it exists in when it has already passed (29 February skips ahead). */
    private fun upcoming(day: Int, month: Int, today: LocalDate): LocalDate? =
        (today.year..today.year + MAX_LEAP_GAP).firstNotNullOfOrNull { year ->
            dateOf(year, month, day)?.takeUnless { it.isBefore(today) }
        }

    /** Leap years can be eight years apart (2096 to 2104). */
    private const val MAX_LEAP_GAP = 8

    private fun dateOf(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (e: java.time.DateTimeException) {
        null
    }
}
