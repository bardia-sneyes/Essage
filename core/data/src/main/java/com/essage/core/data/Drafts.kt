package com.essage.core.data

import kotlinx.coroutines.flow.Flow

/**
 * Text typed into a conversation's composer and not sent yet.
 *
 * [participantKey] ([ParticipantKey.of] the addresses) lets a draft follow a thread the provider
 * re-created, and keeps a draft for a number that has no messages (and maybe no thread) yet.
 */
data class Draft(
    /** The thread it was typed in; -1 when unknown. */
    val threadId: Long,
    val participantKey: String,
    val addresses: List<String>,
    val text: String,
    val updatedAtMillis: Long,
)

/**
 * Unsent composer text, one per conversation. Saving blank text clears the draft.
 * Writes are persisted before the suspend functions return.
 */
interface Drafts {

    /** Every draft, newest first; emits the current list first. */
    fun changes(): Flow<List<Draft>>

    /** Current drafts, newest first. Reads the database on first use; call off the main thread. */
    fun current(): List<Draft>

    /** The draft of a thread, matched by [threadId] or else by its [addresses]. */
    fun find(threadId: Long, addresses: List<String>): Draft? =
        DraftBook.find(current(), threadId, ParticipantKey.of(addresses))

    /** Saves [text] for the conversation; blank text removes its draft. */
    suspend fun save(threadId: Long, addresses: List<String>, text: String)

    /** Removes the conversation's draft (after sending). */
    suspend fun clear(threadId: Long, addresses: List<String>)
}

/** Pure state transitions behind [Drafts]; JVM-testable. Lists are kept newest first. */
object DraftBook {

    /** Thread id wins; otherwise the participant key, when there is one. */
    fun find(drafts: List<Draft>, threadId: Long, participantKey: String): Draft? =
        drafts.firstOrNull { threadId >= 0 && it.threadId == threadId }
            ?: participantKey.takeIf { it.isNotEmpty() }?.let { key -> drafts.firstOrNull { it.participantKey == key } }

    /** Puts [text] in place of the conversation's draft (or removes it when blank). */
    fun save(
        drafts: List<Draft>,
        threadId: Long,
        addresses: List<String>,
        text: String,
        nowMillis: Long,
    ): List<Draft> {
        val key = ParticipantKey.of(addresses)
        val existing = find(drafts, threadId, key)
        val rest = drafts.filterNot { it == existing || (key.isNotEmpty() && it.participantKey == key) }
        if (text.isBlank()) return rest
        val draft = Draft(
            threadId = if (threadId >= 0) threadId else existing?.threadId ?: -1,
            participantKey = key.ifEmpty { existing?.participantKey.orEmpty() },
            addresses = addresses.ifEmpty { existing?.addresses.orEmpty() },
            text = text,
            updatedAtMillis = if (existing?.text == text) existing.updatedAtMillis else nowMillis,
        )
        return listOf(draft) + rest
    }

    fun clear(drafts: List<Draft>, threadId: Long, addresses: List<String>): List<Draft> =
        save(drafts, threadId, addresses, "", 0L)

    /** Addresses as stored in one column; phone numbers and sender ids never contain a newline. */
    fun joinAddresses(addresses: List<String>): String = addresses.joinToString("\n")

    fun splitAddresses(raw: String): List<String> = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
}
