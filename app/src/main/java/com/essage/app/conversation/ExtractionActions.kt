package com.essage.app.conversation

import com.essage.app.R
import com.essage.app.util.AppText
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ExtractionType
import com.essage.core.otp.OtpDetector
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** What a chip under a message does when tapped. Mapped to an Intent by the screen. */
sealed interface ChipAction {
    /** Shown on the chip (the Tag upper-cases it). */
    val label: String

    data class Copy(override val label: String, val text: String) : ChipAction
    data class WebSearch(override val label: String, val query: String) : ChipAction
    data class OpenUrl(override val label: String, val url: String) : ChipAction
    data class Dial(override val label: String, val number: String) : ChipAction
    data class Compose(override val label: String, val address: String) : ChipAction
    data class AddEvent(
        override val label: String,
        val beginMillis: Long,
        val allDay: Boolean,
        val title: String,
        val description: String,
    ) : ChipAction

    /** What a bank text's payment was for; opens its label editor. */
    data class Movement(override val label: String, val movement: String) : ChipAction
}

/** The words on the chips. The defaults are English; the view model passes [localized]. */
class ChipLabels(
    val copy: (String) -> String = { "Copy $it" },
    val track: String = "Track",
    val open: (String) -> String = { "Open $it" },
    val call: (String) -> String = { "Call $it" },
    val copyNumber: String = "Copy number",
    val email: (String) -> String = { "Email $it" },
    val addEvent: (String) -> String = { "Add $it to calendar" },
) {
    companion object {
        /** The labels in the app language (see [AppText]). */
        fun localized(): ChipLabels = ChipLabels(
            copy = { AppText.get(R.string.conv_chip_copy, isolateAlways(it)) },
            track = AppText.get(R.string.conv_chip_track),
            open = { AppText.get(R.string.conv_chip_open, isolateAlways(it)) },
            call = { AppText.get(R.string.conv_chip_call, isolateAlways(it)) },
            copyNumber = AppText.get(R.string.conv_chip_copy_number),
            email = { AppText.get(R.string.conv_chip_email, isolateAlways(it)) },
            addEvent = { AppText.get(R.string.conv_chip_add_event, isolateAlways(it)) },
        )
    }
}

/**
 * Turns what core:intelligence found in a message into chip actions. One-time codes keep their
 * own COPY chip (see MessageBubble). Account numbers, amounts, dates nothing can place, and long
 * or punctuated numbers get no Copy chip: in a bank text they are a wall of buttons nobody taps.
 * Times that only stamp the message ("18:03:45", or the minute it arrived) get no calendar chip,
 * and neither do plans already past: dates are read against when the message was sent.
 * Pure.
 */
object ExtractionActions {

    /** Chips under one bubble at most; a long receipt shouldn't grow a wall of buttons. */
    const val MAX_CHIPS = 6

    private const val MAX_LABEL = 28

    fun chipsFor(
        extractions: List<Extraction>,
        body: String,
        sender: String?,
        now: LocalDateTime,
        zone: ZoneId,
        dayFirst: Boolean = true,
        labels: ChipLabels = ChipLabels(),
        sentAt: LocalDateTime? = null,
    ): List<ChipAction> {
        val seen = HashSet<Pair<ExtractionType, String>>()
        return extractions
            .filter { seen.add(it.type to it.value) }
            .flatMap { actionsFor(it, body, sender, now, zone, dayFirst, labels, sentAt) }
            .distinct()
            .take(MAX_CHIPS)
    }

    fun actionsFor(
        extraction: Extraction,
        body: String,
        sender: String?,
        now: LocalDateTime,
        zone: ZoneId,
        dayFirst: Boolean = true,
        labels: ChipLabels = ChipLabels(),
        sentAt: LocalDateTime? = null,
    ): List<ChipAction> {
        val shown = shorten(extraction.text.trim().ifEmpty { extraction.value })
        return when (extraction.type) {
            ExtractionType.Otp, ExtractionType.AccountNumber, ExtractionType.Amount -> emptyList()
            ExtractionType.TrackingNumber -> listOfNotNull(
                ChipAction.Copy(labels.copy(shorten(extraction.value)), extraction.value).takeIf { copyable(extraction.value) },
                ChipAction.WebSearch(labels.track, "track ${extraction.value}"),
            )
            ExtractionType.Url -> listOf(ChipAction.OpenUrl(labels.open(shorten(hostOf(extraction.value))), extraction.value))
            ExtractionType.PhoneNumber -> listOf(
                ChipAction.Dial(labels.call(shown), extraction.value),
                ChipAction.Copy(labels.copyNumber, extraction.value),
            )
            ExtractionType.Email -> listOf(ChipAction.Compose(labels.email(shorten(extraction.value)), extraction.value))
            ExtractionType.DateTime -> {
                // "tomorrow" and year-less dates mean what they meant when the message was sent.
                val guess = DateTimeGuess.parse(extraction.value, sentAt ?: now, dayFirst)
                // "today" or "next week" alone is no plan: a time or a date has to be written.
                if (guess == null || !DateTimeGuess.namesTimeOrDate(extraction.value) || isStamp(extraction, guess, sentAt) || isPast(guess, now)) {
                    emptyList()
                } else {
                    listOf(
                        ChipAction.AddEvent(
                            label = labels.addEvent(isolate(shown)),
                            beginMillis = beginMillis(guess, zone),
                            allDay = guess.allDay,
                            title = eventTitle(body, sender),
                            description = eventDescription(body),
                        ),
                    )
                }
            }
        }
    }

    /**
     * When the event starts. Calendars read an all-day event as a UTC date, so it is UTC midnight
     * of the date; local midnight would land on the day before east of Greenwich.
     */
    fun beginMillis(guess: GuessedTime, zone: ZoneId): Long =
        if (guess.allDay) guess.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        else guess.toLocalDateTime().atZone(zone).toInstant().toEpochMilli()

    /** "example.com" from "https://www.example.com/a/b?c". */
    fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').removePrefix("www.")

    /** A calendar title: the start of the message, or who sent it. */
    fun eventTitle(body: String, sender: String?): String {
        val line = body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val title = if (line.length > 60) line.take(59).trimEnd() + "…" else line
        return title.ifEmpty { sender.orEmpty() }
    }

    /** How much of the message an event description keeps. */
    const val MAX_DESCRIPTION = 140

    /**
     * What goes into a calendar event's notes: the start of the message, not all of it. Calendars
     * sync to other accounts and are often shared, so a one-time code ([OtpDetector]) and long digit
     * runs (card, account and tracking numbers) are hidden first.
     */
    fun eventDescription(body: String): String {
        val masked = StringBuilder(body)
        OtpDetector.detect(body)?.let { masked.replace(it.start, it.end, HIDDEN) }
        val text = LONG_DIGITS.replace(masked, HIDDEN).trim().replace(WHITESPACE, " ")
        if (text.length <= MAX_DESCRIPTION) return text
        // Never end on half an emoji.
        val cut = text.take(MAX_DESCRIPTION).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
        return cut.trimEnd() + "…"
    }

    private const val HIDDEN = "•••"
    private val LONG_DIGITS = Regex("[0-9\\u06F0-\\u06F9\\u0660-\\u0669]{6,}")
    private val WHITESPACE = Regex("\\s+")

    /** Worth a Copy chip: six characters at most, letters and digits only (no 100,000 or 123-456). */
    fun copyable(text: String): Boolean = text.length <= MAX_COPY && text.all { it.isLetterOrDigit() }

    private const val MAX_COPY = 6
    private const val STAMP_MINUTES = 15
    private val SECONDS = Regex("[0-9۰-۹٠-٩]:[0-9۰-۹٠-٩]{2}:[0-9۰-۹٠-٩]{2}")
    private val TIME_ONLY = Regex("\\d{1,2}:\\d{2}")

    /**
     * When a message was written rather than a plan: a time to the second, a bare time within
     * [STAMP_MINUTES] of when the message arrived, or a moment already past when it arrived.
     */
    private fun isStamp(extraction: Extraction, guess: GuessedTime, sentAt: LocalDateTime?): Boolean {
        if (SECONDS.containsMatchIn(extraction.text)) return true
        sentAt ?: return false
        val time = guess.time
        if (TIME_ONLY.matches(extraction.value) && time != null) {
            val apart = Math.floorMod(time.toSecondOfDay() - sentAt.toLocalTime().toSecondOfDay(), 86_400)
            return minOf(apart, 86_400 - apart) <= STAMP_MINUTES * 60
        }
        return if (time == null) guess.date.isBefore(sentAt.toLocalDate()) else guess.toLocalDateTime().isBefore(sentAt)
    }

    /** A plan whose time has already gone by: an old "delivery tomorrow 17:00" isn't worth a calendar chip. */
    private fun isPast(guess: GuessedTime, now: LocalDateTime): Boolean =
        if (guess.time == null) guess.date.isBefore(now.toLocalDate()) else guess.toLocalDateTime().isBefore(now)

    private fun shorten(text: String): String =
        if (text.length > MAX_LABEL) text.take(MAX_LABEL - 1).trimEnd() + "…" else text
}

/**
 * Wraps right-to-left text (a Persian date) in Unicode isolates so it keeps its own order inside
 * an English sentence instead of scrambling the words around it. Left-to-right text is unchanged.
 */
internal fun isolate(text: String): String =
    if (text.any { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }) {
        "\u2068$text\u2069"
    } else {
        text
    }

/**
 * Wraps [text] in first-strong isolates whatever it holds. [isolate] leaves "+989121234567" alone,
 * but inside Persian text its leading plus then lands on the wrong end of the number.
 */
internal fun isolateAlways(text: String): String = "\u2068$text\u2069"
