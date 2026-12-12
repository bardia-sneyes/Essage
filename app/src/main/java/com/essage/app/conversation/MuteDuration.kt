package com.essage.app.conversation

import com.essage.core.data.MUTED_FOREVER
import com.essage.app.util.TimeFormat
import java.time.ZoneId
import java.util.Locale

/** The mute choices of a conversation. [millis] null means until unmuted. */
enum class MuteDuration(val label: String, val millis: Long?) {
    OneHour("1 hour", 60L * 60 * 1000),
    EightHours("8 hours", 8L * 60 * 60 * 1000),
    OneDay("1 day", 24L * 60 * 60 * 1000),
    Always("Always", null);

    /** When the mute ends if it starts at [nowMillis]; [MUTED_FOREVER] for [Always]. */
    fun untilMillis(nowMillis: Long): Long {
        val length = millis ?: return MUTED_FOREVER
        // Saturate instead of wrapping for absurd clocks.
        return if (nowMillis > MUTED_FOREVER - length) MUTED_FOREVER else nowMillis + length
    }

    companion object {
        /**
         * The header line of a muted thread: "Muted", "Muted until 17:30" today, else with the
         * weekday ("Muted until Tue 09:00"). Null when not muted at [nowMillis]. The screen passes
         * [muted] and [mutedUntil] in the app language; the defaults are English.
         */
        fun describe(
            untilMillis: Long?,
            nowMillis: Long,
            zone: ZoneId = ZoneId.systemDefault(),
            locale: Locale = Locale.getDefault(),
            muted: String = "Muted",
            mutedUntil: (String) -> String = { "Muted until $it" },
        ): String? {
            if (untilMillis == null || untilMillis <= nowMillis) return null
            if (untilMillis == MUTED_FOREVER) return muted
            val today = TimeFormat.epochDay(nowMillis, zone) == TimeFormat.epochDay(untilMillis, zone)
            return mutedUntil(if (today) TimeFormat.clock(untilMillis, zone, locale) else TimeFormat.weekdayClock(untilMillis, zone, locale))
        }
    }
}
