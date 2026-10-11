package com.essage.app.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Timestamps as the UI shows them. Pure: callers pass "now", the zone and the locale. */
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
        val pattern = when {
            days <= 0L -> "HH:mm"
            days < 7L -> "EEE"
            time.year == today.year -> "d MMM"
            else -> "d MMM yy"
        }
        return DateTimeFormatter.ofPattern(pattern, locale).format(time)
    }

    /** Message meta: always the 24h clock. */
    fun clock(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(Instant.ofEpochMilli(millis).atZone(zone))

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
            time.year == today.year -> DateTimeFormatter.ofPattern("EEE d MMM", locale).format(time)
            else -> DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(time)
        }
    }

    /** When a scheduled message goes out: "Today 17:00", "Tomorrow 09:00", "Tue 14 Oct 17:00". */
    fun scheduleLabel(
        millis: Long,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val time = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone)
        val days = ChronoUnit.DAYS.between(today.toLocalDate(), time.toLocalDate())
        val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).format(time)
        val day = when {
            days == 0L -> relativeDay(RelativeDay.Today, locale)
            days == 1L -> relativeDay(RelativeDay.Tomorrow, locale)
            days == -1L -> relativeDay(RelativeDay.Yesterday, locale)
            time.year == today.year -> DateTimeFormatter.ofPattern("EEE d MMM", locale).format(time)
            else -> DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(time)
        }
        return "$day $clock"
    }

    private enum class RelativeDay { Today, Yesterday, Tomorrow }

    /**
     * "Today" and friends in the reader's language. The month and weekday names around them come
     * from [DateTimeFormatter] in the same [locale]; these three words are ours.
     */
    private fun relativeDay(day: RelativeDay, locale: Locale): String = when (locale.language) {
        "fa" -> when (day) {
            RelativeDay.Today -> "امروز"
            RelativeDay.Yesterday -> "دیروز"
            RelativeDay.Tomorrow -> "فردا"
        }
        "ar" -> when (day) {
            RelativeDay.Today -> "اليوم"
            RelativeDay.Yesterday -> "أمس"
            RelativeDay.Tomorrow -> "غدًا"
        }
        else -> day.name
    }

    /** Days since the epoch in [zone]; equal values mean the same calendar day. */
    fun epochDay(millis: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()
}
