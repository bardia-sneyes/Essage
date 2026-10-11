package com.essage.app.conversation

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
    ): List<ChipAction> {
        val seen = HashSet<Pair<ExtractionType, String>>()
        return extractions
            .filter { seen.add(it.type to it.value) }
            .flatMap { actionsFor(it, body, sender, now, zone, dayFirst) }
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
    ): List<ChipAction> {
        val shown = shorten(extraction.text.trim().ifEmpty { extraction.value })
        return when (extraction.type) {
            ExtractionType.Otp, ExtractionType.AccountNumber -> emptyList()
            ExtractionType.Amount -> listOf(ChipAction.Copy("Copy $shown", extraction.text.trim()))
            ExtractionType.TrackingNumber -> listOf(
                ChipAction.Copy("Copy ${shorten(extraction.value)}", extraction.value),
                ChipAction.WebSearch("Track", "track ${extraction.value}"),
            )
            ExtractionType.Url -> listOf(ChipAction.OpenUrl("Open ${shorten(hostOf(extraction.value))}", extraction.value))
            ExtractionType.PhoneNumber -> listOf(
                ChipAction.Dial("Call $shown", extraction.value),
                ChipAction.Copy("Copy number", extraction.value),
            )
            ExtractionType.Email -> listOf(ChipAction.Compose("Email ${shorten(extraction.value)}", extraction.value))
            ExtractionType.DateTime -> {
                val guess = DateTimeGuess.parse(extraction.value, now, dayFirst)
                if (guess == null) {
                    listOf(ChipAction.Copy("Copy $shown", extraction.text.trim()))
                } else {
                    listOf(
                        ChipAction.AddEvent(
                            label = "Add ${isolate(shown)} to calendar",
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
