package com.essage.core.data

import com.essage.core.telephony.Conversation
import kotlinx.coroutines.flow.Flow

/** Mute value meaning "until unmuted". */
const val MUTED_FOREVER: Long = Long.MAX_VALUE

/** Per-conversation choices of the user. Absent from the maps below = nothing set. */
data class ConversationFlags(
    val threadId: Long,
    /** [ParticipantKey.of] the thread's addresses; lets state follow a re-created thread. */
    val participantKey: String,
    /** When it was pinned; pinned conversations are listed oldest pin first. */
    val pinnedAtMillis: Long? = null,
    /** When it was archived. A newer message brings an unmuted conversation back to the inbox. */
    val archivedAtMillis: Long? = null,
    /** Notifications are silenced until this time ([MUTED_FOREVER] for always). */
    val mutedUntilMillis: Long? = null,
    /** The name the user gave the conversation (groups); null keeps the members' names. */
    val name: String? = null,
) {
    val isPinned: Boolean get() = pinnedAtMillis != null
    val isArchived: Boolean get() = archivedAtMillis != null

    fun isMuted(nowMillis: Long = System.currentTimeMillis()): Boolean =
        mutedUntilMillis != null && mutedUntilMillis > nowMillis
}

/** A conversation of the inbox together with its flags. */
data class ConversationItem(
    /** Carries the user's name for it, if any, as [Conversation.customTitle]. */
    val conversation: Conversation,
    val flags: ConversationFlags?,
    /** Muted right now (evaluated when the list was emitted). */
    val isMuted: Boolean,
) {
    val threadId: Long get() = conversation.threadId
    val isPinned: Boolean get() = flags?.isPinned == true
    val isArchived: Boolean get() = flags?.isArchived == true
}

/** The inbox split the way the conversation list shows it. */
data class OrganizedConversations(
    /** Pinned, in pin order (first pinned first). */
    val pinned: List<ConversationItem>,
    /** Neither pinned nor archived, newest first (order of the source list). */
    val inbox: List<ConversationItem>,
    /** Archived, newest first. */
    val archived: List<ConversationItem>,
)

/**
 * Pinned, archived and muted conversations, stored locally (the system provider has no such
 * columns). Writes are serialized and persisted before the suspend function returns.
 *
 * Thread ids are not stable: the provider deletes a thread with its last message and creates a
 * new id when the next one arrives, and ids differ on another phone. Each entry therefore also
 * keeps the [ParticipantKey]; [reconcile] moves entries onto the current thread for that key and
 * prunes entries whose conversation has been gone for a week.
 */
interface ConversationPrefs {

    /** All flags, keyed by thread id. Emits the current state first. */
    fun flags(): Flow<Map<Long, ConversationFlags>>

    fun pinnedThreadIds(): Flow<Set<Long>>

    fun archivedThreadIds(): Flow<Set<Long>>

    /**
     * Splits [conversations] (e.g. `telephony.repository.conversations()`) into pinned / inbox /
     * archived, reconciling stored state with the threads that exist on the way. The single
     * call the conversation list screen needs.
     */
    fun organize(conversations: Flow<List<Conversation>>): Flow<OrganizedConversations>

    /** Pinning un-archives. [addresses]: the thread's recipients (for the participant key). */
    suspend fun pin(threadId: Long, addresses: List<String>)

    suspend fun unpin(threadId: Long)

    /** Archiving un-pins. */
    suspend fun archive(threadId: Long, addresses: List<String>)

    suspend fun unarchive(threadId: Long)

    /** Silences notifications until [untilMillis] ([MUTED_FOREVER] by default). */
    suspend fun mute(threadId: Long, addresses: List<String>, untilMillis: Long = MUTED_FOREVER)

    suspend fun unmute(threadId: Long)

    /** Names the conversation (a group); a null or blank [name] goes back to the members' names. */
    suspend fun rename(threadId: Long, addresses: List<String>, name: String?)

    /**
     * The name the user gave [threadId], for receivers and notifications. Blocking: reads the
     * database on first use, so call it off the main thread.
     */
    fun nameOf(threadId: Long): String?

    /** Drops everything stored for a thread; call when the user deletes the conversation. */
    suspend fun forget(threadId: Long)

    /**
     * Notification check for receivers. Matches the thread id, or else the thread's participants
     * ([recipients], or just the sender's [address] when null: a one-to-one conversation).
     * Blocking: reads the database on first use, so call it off the main thread (the receivers'
     * goAsync worker).
     */
    fun isMuted(
        threadId: Long,
        address: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
        recipients: Collection<String>? = null,
    ): Boolean

    /**
     * Re-attaches entries to the current thread ids (by participant key), clears expired mutes,
     * un-archives conversations with newer messages and prunes long-gone ones. [organize] does
     * this automatically; call it yourself after restoring a backup or bulk-deleting threads.
     * An empty list is ignored (more likely a missing permission than an empty phone).
     */
    suspend fun reconcile(conversations: List<Conversation>)
}

suspend fun ConversationPrefs.pin(conversation: Conversation) =
    pin(conversation.threadId, conversation.recipients.map { it.address })

suspend fun ConversationPrefs.archive(conversation: Conversation) =
    archive(conversation.threadId, conversation.recipients.map { it.address })

suspend fun ConversationPrefs.mute(conversation: Conversation, untilMillis: Long = MUTED_FOREVER) =
    mute(conversation.threadId, conversation.recipients.map { it.address }, untilMillis)
