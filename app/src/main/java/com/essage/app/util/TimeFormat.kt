package com.essage.app.util

import android.icu.text.SimpleDateFormat
import android.icu.util.Calendar
import android.icu.util.TimeZone
import android.icu.util.ULocale
import androidx.annotation.StringRes
import com.essage.app.R
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Timestamps as the UI shows them. Callers pass "now", the zone and the locale. Persian shows
 * Jalali (solar hijri) dates; every other language the Gregorian calendar.
 */
object TimeFormat {

    /** Inbox rows: 09:41 today, a weekday within the last week, else a short date. */
    fun conversationTime(
        millis: Long,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone)
        val days = ChronoUnit.DAYS.between(time.toLocalDate(), today.toLocalDate())
        val patterns = Patterns.of(locale)
        val pattern = when {
            days <= 0L -> CLOCK_24
            days < 7L -> patterns.weekday
            sameYear(time, today, locale) -> patterns.dayMonth
            else -> patterns.dayMonthShortYear
        }
        return format(pattern, time, locale)
    }

    /** Message meta: always the 24h clock. */
    fun clock(millis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        format(CLOCK_24, Instant.ofEpochMilli(millis).atZone(zone), clockLocale(locale))

    /** A moment in the coming week: "Tue 09:00". */
    fun weekdayClock(millis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        format("EEE $CLOCK_24", Instant.ofEpochMilli(millis).atZone(zone), locale)

    /** To the second, for a message's details: "12 Oct 2026, 09:41:07". */
    fun exact(millis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val patterns = Patterns.of(locale)
        return format("${patterns.dayMonthYear}${patterns.comma} HH:mm:ss", Instant.ofEpochMilli(millis).atZone(zone), locale)
    }

    /** "October 2026". */
    fun monthYear(millis: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        format(Patterns.of(locale).monthYear, Instant.ofEpochMilli(millis).atZone(zone), locale)

    /** Day separators in a conversation: Today, Yesterday, Mon 12 Oct, 12 Oct 2025. */
    fun dayLabel(
        millis: Long,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone)
        val days = ChronoUnit.DAYS.between(time.toLocalDate(), today.toLocalDate())
        return when {
            days == 0L -> relativeDay(RelativeDay.Today, locale)
            days == 1L -> relativeDay(RelativeDay.Yesterday, locale)
            else -> longDate(time, today, locale)
        }
    }

    /**
     * When a scheduled message goes out: "Today 17:00", "Tomorrow 09:00", "Tue 14 Oct 17:00".
     * The clock follows the phone's 12 or 24-hour setting ([is24Hour]).
     */
    fun scheduleLabel(
        millis: Long,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        is24Hour: Boolean = AppText.is24Hour(),
    ): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone)
        val days = ChronoUnit.DAYS.between(today.toLocalDate(), time.toLocalDate())
        val clock = if (is24Hour) format(CLOCK_24, time, clockLocale(locale)) else format(CLOCK_12, time, locale)
        val day = when {
            days == 0L -> relativeDay(RelativeDay.Today, locale)
            days == 1L -> relativeDay(RelativeDay.Tomorrow, locale)
            days == -1L -> relativeDay(RelativeDay.Yesterday, locale)
            else -> longDate(time, today, locale)
        }
        return isolateMixed("$day $clock")
    }

    /** "Mon 12 Oct" within [today]'s year, else "12 Oct 2025". */
    private fun longDate(time: ZonedDateTime, today: ZonedDateTime, locale: Locale): String {
        val patterns = Patterns.of(locale)
        val pattern = if (sameYear(time, today, locale)) patterns.weekdayDayMonth else patterns.dayMonthYear
        return format(pattern, time, locale)
    }

    private enum class RelativeDay(@StringRes val res: Int, val english: String) {
        Today(R.string.time_today, "Today"),
        Yesterday(R.string.time_yesterday, "Yesterday"),
        Tomorrow(R.string.time_tomorrow, "Tomorrow"),
    }

    /**
     * "Today" and friends in the reader's language. The month and weekday names around them come
     * from the formatters in the same [locale]; these three words are ours, from the string resources.
     */
    private fun relativeDay(day: RelativeDay, locale: Locale): String =
        // Plain JVM tests have no resources installed.
        AppText.getFor(locale, day.res).ifEmpty { day.english }

    /** Days since the epoch in [zone]; equal values mean the same calendar day. */
    fun epochDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    private const val CLOCK_24 = "HH:mm"
    private const val CLOCK_12 = "h:mm a"

    /** The date patterns of one language. */
    private class Patterns(
        val weekday: String = "EEE",
        val dayMonth: String = "d MMM",
        val dayMonthShortYear: String = "d MMM yy",
        val weekdayDayMonth: String = "EEE d MMM",
        val dayMonthYear: String = "d MMM yyyy",
        val monthYear: String = "MMMM yyyy",
        val comma: String = ",",
    ) {
        companion object {
            // A two-digit Jalali year ("05") reads as nothing; the whole year does.
            private val persian = Patterns(dayMonthShortYear = "d MMM y", dayMonthYear = "d MMM y", monthYear = "MMMM y", comma = "،")
            private val default = Patterns()

            fun of(locale: Locale): Patterns = if (isPersian(locale)) persian else default
        }
    }

    private fun isPersian(locale: Locale) = locale.language == "fa"

    /** A bare clock has no words: Persian digits in Persian, plain ones in every other language. */
    private fun clockLocale(locale: Locale): Locale = if (isPersian(locale)) locale else Locale.ROOT

    private fun sameYear(a: ZonedDateTime, b: ZonedDateTime, locale: Locale): Boolean =
        if (isPersian(locale)) {
            Jalali.year(a.toInstant().toEpochMilli(), a.zone) == Jalali.year(b.toInstant().toEpochMilli(), b.zone)
        } else {
            a.year == b.year
        }

    private fun format(pattern: String, time: ZonedDateTime, locale: Locale): String =
        if (isPersian(locale)) {
            Jalali.format(pattern, time.toInstant().toEpochMilli(), time.zone)
        } else {
            gregorian(pattern, locale).format(time)
        }

    /** Formatters are immutable and building one parses its pattern: one per pattern and language. */
    private val gregorianFormatters = ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()

    private fun gregorian(pattern: String, locale: Locale): DateTimeFormatter =
        gregorianFormatters.getOrPut(pattern to locale) { DateTimeFormatter.ofPattern(pattern, locale) }

    /**
     * Wraps a label that mixes right-to-left and left-to-right letters in a first-strong isolate,
     * so it keeps its own order when it is placed inside a sentence of the other direction.
     */
    private fun isolateMixed(label: String): String {
        var rtl = false
        var ltr = false
        for (c in label) {
            when (Character.getDirectionality(c)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> rtl = true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltr = true
            }
        }
        return if (rtl && ltr) "$FIRST_STRONG_ISOLATE$label$POP_ISOLATE" else label
    }

    private const val FIRST_STRONG_ISOLATE = '⁨'
    private const val POP_ISOLATE = '⁩'

    /**
     * The Persian (Jalali) calendar through ICU, which Android ships from API 24, in Persian digits.
     */
    private object Jalali {
        private val locale = ULocale("fa@calendar=persian;numbers=arabext")

        /** ICU formatters are not thread safe; each is used under its own lock. */
        private val formatters = ConcurrentHashMap<String, SimpleDateFormat>()

        fun format(pattern: String, millis: Long, zone: ZoneId): String {
            val formatter = formatters.getOrPut(pattern) { SimpleDateFormat(pattern, locale) }
            return synchronized(formatter) {
                formatter.timeZone = timeZone(millis, zone)
                formatter.format(millis)
            }
        }

        fun year(millis: Long, zone: ZoneId): Int =
            Calendar.getInstance(timeZone(millis, zone), locale).apply { timeInMillis = millis }.get(Calendar.YEAR)

        /** The zone's offset at that instant ("GMT+03:30"), which is all a single date needs. */
        private fun timeZone(millis: Long, zone: ZoneId): TimeZone {
            val minutes = zone.rules.getOffset(Instant.ofEpochMilli(millis)).totalSeconds / SECONDS_PER_MINUTE
            val sign = if (minutes < 0) '-' else '+'
            val abs = kotlin.math.abs(minutes)
            return TimeZone.getTimeZone(String.format(Locale.ROOT, "GMT%c%02d:%02d", sign, abs / MINUTES_PER_HOUR, abs % MINUTES_PER_HOUR))
        }

        private const val SECONDS_PER_MINUTE = 60
        private const val MINUTES_PER_HOUR = 60
    }
}
