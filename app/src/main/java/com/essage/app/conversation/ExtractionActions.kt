package com.essage.app.conversation

import com.essage.app.R
import com.essage.app.util.AppText
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ExtractionType
import java.time.LocalDateTime
import java.time.ZoneId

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
            copy = { AppText.get(R.string.conv_chip_copy, it) },
            track = AppText.get(R.string.conv_chip_track),
            open = { AppText.get(R.string.conv_chip_open, it) },
            call = { AppText.get(R.string.conv_chip_call, it) },
            copyNumber = AppText.get(R.string.conv_chip_copy_number),
            email = { AppText.get(R.string.conv_chip_email, it) },
            addEvent = { AppText.get(R.string.conv_chip_add_event, it) },
        )
    }
}

/**
 * Turns what core:intelligence found in a message into chip actions. One-time codes keep their
 * own COPY chip (see MessageBubble) and account numbers get none. Pure.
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
    ): List<ChipAction> {
        val seen = HashSet<Pair<ExtractionType, String>>()
        return extractions
            .filter { seen.add(it.type to it.value) }
            .flatMap { actionsFor(it, body, sender, now, zone, dayFirst, labels) }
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
    ): List<ChipAction> {
        val shown = shorten(extraction.text.trim().ifEmpty { extraction.value })
        return when (extraction.type) {
            ExtractionType.Otp, ExtractionType.AccountNumber -> emptyList()
            ExtractionType.Amount -> listOf(ChipAction.Copy(labels.copy(shown), extraction.text.trim()))
            ExtractionType.TrackingNumber -> listOf(
                ChipAction.Copy(labels.copy(shorten(extraction.value)), extraction.value),
                ChipAction.WebSearch(labels.track, "track ${extraction.value}"),
            )
            ExtractionType.Url -> listOf(ChipAction.OpenUrl(labels.open(shorten(hostOf(extraction.value))), extraction.value))
            ExtractionType.PhoneNumber -> listOf(
                ChipAction.Dial(labels.call(shown), extraction.value),
                ChipAction.Copy(labels.copyNumber, extraction.value),
            )
            ExtractionType.Email -> listOf(ChipAction.Compose(labels.email(shorten(extraction.value)), extraction.value))
            ExtractionType.DateTime -> {
                val guess = DateTimeGuess.parse(extraction.value, now, dayFirst)
                if (guess == null) {
                    listOf(ChipAction.Copy(labels.copy(shown), extraction.text.trim()))
                } else {
                    listOf(
                        ChipAction.AddEvent(
                            label = labels.addEvent(isolate(shown)),
                            beginMillis = guess.toLocalDateTime().atZone(zone).toInstant().toEpochMilli(),
                            allDay = guess.allDay,
                            title = eventTitle(body, sender),
                            description = body,
                        ),
                    )
                }
            }
        }
    }

    /** "example.com" from "https://www.example.com/a/b?c". */
    fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').removePrefix("www.")

    /** A calendar title: the start of the message, or who sent it. */
    fun eventTitle(body: String, sender: String?): String {
        val line = body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val title = if (line.length > 60) line.take(59).trimEnd() + "…" else line
        return title.ifEmpty { sender.orEmpty() }
    }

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
