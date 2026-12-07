package com.essage.core.data

import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SenderHistory
import com.essage.core.intelligence.SpamFilter
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessagesRepository

/**
 * Whether an archived thread should come back to the inbox for what arrived since it was archived.
 * A text the user would never see (hidden by "Hide each message" or the ad filter) or one the spam
 * lists call spam does not bring it back; anything else does, including the user's own message.
 */
internal object ArchiveWake {

    /** How many of the thread's newest messages are read; more than that since archiving is judged by these. */
    const val LOOKBACK = 30

    /** True to bring the thread back, false to keep it archived, null when the thread can't be read. */
    suspend fun wakes(repository: MessagesRepository, filter: SpamFilter, waking: Waking): Boolean? {
        val newer = repository.recentMessages(waking.threadId, LOOKBACK).filter { it.dateMillis > waking.archivedAtMillis }
        if (newer.isEmpty()) return null
        if (newer.any { !maybeSilent(it) }) return true
        val recipients = repository.conversation(waking.threadId)?.recipients.orEmpty()
        val contacts = recipients.filter { it.displayName != null }.mapTo(HashSet()) { ParticipantKey.of(listOf(it.address)) }
        // Whether the user ever wrote here (and, for the ad filter's Balanced, a service's texts).
        val history = if (filter.options.ads == AdsFilter.Off) {
            null
        } else {
            val sample = repository.threadSample(waking.threadId, SAMPLE)
            filter.history(sample.hasOutgoing, sample.incoming, recipients.firstOrNull()?.address)
        }
        return wakes(newer, filter, { ParticipantKey.of(listOf(it)) in contacts }, history)
    }

    /** [newer] (the messages since archiving) include one the user would see. */
    fun wakes(newer: List<Message>, filter: SpamFilter, isContact: (String) -> Boolean, history: SenderHistory?): Boolean =
        newer.any { m -> !maybeSilent(m) || !silent(filter, m, isContact(m.address), history) }

    /** Only someone else's text can be hidden; the user's own messages and pictures always show. */
    private fun maybeSilent(message: Message) = message.direction == Direction.Incoming && message.body.isNotBlank()

    /** [message] is hidden, or spam by the user's lists. */
    private fun silent(filter: SpamFilter, message: Message, fromContact: Boolean, history: SenderHistory?): Boolean {
        val input = MessageInput(
            body = message.body,
            sender = message.address,
            senderIsContact = fromContact,
            timestampMillis = message.dateMillis,
            history = history,
        )
        return filter.hides(input) || filter.judge(input).isSpam
    }

    private const val SAMPLE = 5
}
