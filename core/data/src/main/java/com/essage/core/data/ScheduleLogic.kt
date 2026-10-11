package com.essage.core.data

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** What to do with a pending scheduled message at a given moment. */
sealed interface FireDecision {
    /** Not due yet: keep an alarm for [atMillis]. */
    data class Wait(val atMillis: Long) : FireDecision

    data object SendNow : FireDecision

    /** Due too long ago; see [ScheduledState.Missed]. */
    data object Missed : FireDecision
}

/** Pure timing rules of scheduled messages; JVM-testable. */
object ScheduleLogic {

    const val DEFAULT_MAX_LATENESS_MILLIS: Long = 24L * 60 * 60 * 1000

    /** Alarms may fire a little early (window alarms); this much early still counts as due. */
    const val EARLY_TOLERANCE_MILLIS: Long = 1_000

    fun decide(sendAtMillis: Long, nowMillis: Long, maxLatenessMillis: Long = DEFAULT_MAX_LATENESS_MILLIS): FireDecision =
        when {
            sendAtMillis > nowMillis + EARLY_TOLERANCE_MILLIS -> FireDecision.Wait(sendAtMillis)
            nowMillis - sendAtMillis <= maxLatenessMillis -> FireDecision.SendNow
            else -> FireDecision.Missed
        }

    /** Time for the single alarm: the earliest pending send time, or null when none. */
    fun nextAlarm(pendingSendTimes: Collection<Long>): Long? = pendingSendTimes.minOrNull()

    /**
     * Converts a wall-clock time picked in the UI to an absolute instant. A time inside a DST gap
     * (e.g. 02:30 on spring-forward day) moves forward by the gap; an ambiguous time in the
     * autumn overlap uses the earlier offset.
     */
    fun toEpochMillis(local: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()): Long =
        ZonedDateTime.ofLocal(local, zone, null).toInstant().toEpochMilli()

    /** Picker helper: true when [sendAtMillis] is still in the future. */
    fun validate(sendAtMillis: Long, nowMillis: Long): Boolean = sendAtMillis > nowMillis
}
