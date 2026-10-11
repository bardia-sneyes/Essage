package com.essage.app.conversation

import com.essage.app.util.Addresses
import com.essage.app.util.TimeFormat
import com.essage.core.intelligence.Extraction
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import java.time.ZoneId

/** One row of the conversation list: a day separator or a message. */
sealed interface ConversationEntry {
    val key: String

    data class Day(val millis: Long, val epochDay: Long) : ConversationEntry {
        override val key: String get() = "day-$epochDay"
    }

    data class Bubble(
        val message: Message,
        /** A one-time code inside an incoming message, at or above the popup threshold. */
        val code: OtpMatch?,
        /** Time and status are shown once per run of messages from the same side. */
        val showMeta: Boolean,
        /** In a group, the sender's name above the first incoming bubble of each run. */
        val sender: String? = null,
        /** Key facts found in an incoming message (links, numbers, dates...), for links in the text. */
        val extractions: List<Extraction> = emptyList(),
        /** What the chips under an incoming message do. */
        val chips: List<ChipAction> = emptyList(),
        /** First / last message of a run from the same side: bubbles round off at the run's ends. */
        val startsRun: Boolean = true,
        val endsRun: Boolean = true,
    ) : ConversationEntry {
        override val key: String get() = ConversationEntries.keyOf(message)
    }
}

object ConversationEntries {
    /** Stable list key of a message; SMS and MMS ids overlap, so the kind is part of it. */
    fun keyOf(message: Message): String = (if (message.isMms) "mms-" else "sms-") + message.id

    /** Messages within this gap and from the same side share one time/status line. */
    const val GROUP_GAP_MS = 5 * 60 * 1000L

    /**
     * Turns oldest-first [messages] into oldest-first entries with a [ConversationEntry.Day]
     * before each new calendar day. The screen reverses them for its bottom-anchored list.
     *
     * [senderLabel] is set for group threads: runs then also break when the sender changes,
     * and each incoming run is labelled with its sender.
     */
    fun build(
        messages: List<Message>,
        detect: (String, String?) -> OtpMatch?,
        threshold: Float,
        zone: ZoneId = ZoneId.systemDefault(),
        senderLabel: ((String) -> String)? = null,
        /** Finds key facts in an incoming message; null skips extraction. */
        extract: ((Message) -> List<Extraction>)? = null,
        /** Turns those facts into chip actions. */
        chips: ((Message, List<Extraction>) -> List<ChipAction>)? = null,
    ): List<ConversationEntry> {
        val out = ArrayList<ConversationEntry>(messages.size + 8)
        var lastDay = Long.MIN_VALUE
        messages.forEachIndexed { index, message ->
            val day = TimeFormat.epochDay(message.dateMillis, zone)
            if (day != lastDay) {
                out += ConversationEntry.Day(message.dateMillis, day)
                lastDay = day
            }
            val next = messages.getOrNull(index + 1)
            val group = senderLabel != null
            val endsRun = next == null ||
                next.direction != message.direction ||
                next.dateMillis - message.dateMillis > GROUP_GAP_MS ||
                TimeFormat.epochDay(next.dateMillis, zone) != day ||
                (group && !sameSender(next, message))
            val previous = messages.getOrNull(index - 1)
            val startsRun = previous == null ||
                previous.direction != message.direction ||
                message.dateMillis - previous.dateMillis > GROUP_GAP_MS ||
                TimeFormat.epochDay(previous.dateMillis, zone) != day ||
                !sameSender(previous, message)
            val sender = if (senderLabel != null && message.direction == Direction.Incoming && startsRun) {
                senderLabel(message.address)
            } else {
                null
            }
            val code = if (message.direction == Direction.Incoming) {
                detect(message.body, message.address)?.takeIf { it.confidence >= threshold }
            } else {
                null
            }
            val showMeta = endsRun || message.status == MessageStatus.Failed || message.status == MessageStatus.Sending
            val found = if (extract != null && message.direction == Direction.Incoming && message.body.isNotBlank()) {
                extract(message)
            } else {
                emptyList()
            }
            val actions = if (chips != null && found.isNotEmpty()) chips(message, found) else emptyList()
            out += ConversationEntry.Bubble(message, code, showMeta, sender, found, actions, startsRun, endsRun)
        }
        return out
    }

    private fun sameSender(a: Message, b: Message): Boolean =
        a.direction == b.direction && (a.direction == Direction.Outgoing || Addresses.same(a.address, b.address))
}
