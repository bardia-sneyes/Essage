package com.essage.core.data

import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import kotlinx.coroutines.flow.Flow

/**
 * A message the user starred. A copy of what the Starred screen shows is kept with it, so the
 * list needs no provider query per row.
 */
data class StarredMessage(
    /** [StarredMessages.keyOf] the message. */
    val key: String,
    val messageId: Long,
    val isMms: Boolean,
    val threadId: Long,
    val address: String,
    /** The conversation's title when it was starred. */
    val title: String,
    val text: String,
    val outgoing: Boolean,
    val dateMillis: Long,
    val starredAtMillis: Long,
)

/** Starred messages, stored locally (the provider has no such flag for SMS and MMS together). */
interface StarredMessages {

    /** Everything starred, most recently starred first; emits the current list first. */
    fun changes(): Flow<List<StarredMessage>>

    /** Stars [messages] of the conversation called [title]. Already starred ones stay as they are. */
    suspend fun star(messages: List<Message>, title: String)

    /** Unstars by [keyOf]; unknown keys are ignored. */
    suspend fun unstar(keys: Collection<String>)

    companion object {
        /** SMS and MMS ids overlap, so the kind is part of the key ("sms-12", "mms-12"). */
        fun keyOf(id: Long, isMms: Boolean): String = (if (isMms) "mms-" else "sms-") + id

        fun keyOf(message: Message): String = keyOf(message.id, message.isMms)

        /** The row stored for [message]. */
        fun entryOf(message: Message, title: String, nowMillis: Long) = StarredMessage(
            key = keyOf(message),
            messageId = message.id,
            isMms = message.isMms,
            threadId = message.threadId,
            address = message.address,
            title = title,
            text = message.body.ifEmpty { message.subject.orEmpty() },
            outgoing = message.direction == Direction.Outgoing,
            dateMillis = message.dateMillis,
            starredAtMillis = nowMillis,
        )
    }
}
