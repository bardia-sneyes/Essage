package com.essage.app.notifications

/**
 * Stable ids that tie one thread's shortcut, locus, notification channel and bubble together.
 * The system remembers per-conversation settings (priority, bubbles, sound) under these, so they
 * must never change for a thread.
 */
object ConversationIds {
    private const val SHORTCUT_PREFIX = "thread_"
    private const val CHANNEL_PREFIX = "conversation_"
    const val PENDING_MMS_TAG_PREFIX = "mms_pending:"
    private const val CODE_TAG = "code"
    private const val CODE_MMS_TAG = "code:mms"

    /** Shortcut id, also the LocusId and the channel's conversation id. */
    fun shortcutId(threadId: Long): String = "$SHORTCUT_PREFIX$threadId"

    /** Key of the Person on a thread's shortcut: the other side's address, or the thread for a group. */
    fun personKey(threadId: Long, address: String?): String =
        address?.takeIf { it.isNotBlank() } ?: shortcutId(threadId)

    /** The per-conversation notification channel, created only when the user asks for it. */
    fun channelId(threadId: Long): String = "$CHANNEL_PREFIX$threadId"

    /** The thread a shortcut id belongs to, or null for any other id. */
    fun threadIdOfShortcut(id: String): Long? =
        id.takeIf { it.startsWith(SHORTCUT_PREFIX) }?.removePrefix(SHORTCUT_PREFIX)?.toLongOrNull()?.takeIf { it >= 0 }

    /** The thread a conversation channel id belongs to, or null for any other channel. */
    fun threadIdOfChannel(id: String): Long? =
        id.takeIf { it.startsWith(CHANNEL_PREFIX) }?.removePrefix(CHANNEL_PREFIX)?.toLongOrNull()?.takeIf { it >= 0 }

    /** Notification tag of "picture message waiting" notices in one thread (id = the MMS row). */
    fun pendingMmsTag(threadId: Long): String = "$PENDING_MMS_TAG_PREFIX$threadId"

    /** "Not sent to X" for a thread. */
    fun notSentTag(threadId: Long): String = "not_sent:$threadId"

    /**
     * Notification tag of a code card. SMS and MMS rows share ids, so an MMS gets its own tag; the
     * SMS tag stays what it always was, so cards posted before an update are still found.
     */
    fun codeTag(isMms: Boolean): String = if (isMms) CODE_MMS_TAG else CODE_TAG

    /**
     * Data URI of a thread's bubble activity. Distinct per thread so documentLaunchMode="always"
     * keeps one bubble task per conversation and their PendingIntents never collapse into one.
     */
    fun bubbleUri(threadId: Long): String = "essage://bubble/thread/$threadId"
}
