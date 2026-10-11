package com.essage.app.inbox

import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Conversation

/** The smart inbox chips, in display order. [category] null means "everything but spam". */
enum class InboxFilter(val label: String, val category: MessageCategory?) {
    All("All", null),
    Personal("Personal", MessageCategory.Personal),
    Codes("Codes", MessageCategory.Otp),
    Transactions("Transactions", MessageCategory.Transaction),
    Deliveries("Deliveries", MessageCategory.Delivery),
    Promotions("Promotions", MessageCategory.Promotion),
    Alerts("Alerts", MessageCategory.Alert),
    Spam("Spam", MessageCategory.Spam),
}

/** What the classifier decided for one thread; cached per (thread, latest message time). */
data class Classification(
    /** The code in the latest message, if it reads like a one-time code. */
    val code: String?,
    val category: MessageCategory,
)

data class InboxItem(
    val conversation: Conversation,
    val code: String?,
    val category: MessageCategory,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
) {
    val threadId: Long get() = conversation.threadId
    val isSpam: Boolean get() = category == MessageCategory.Spam
    val addresses: List<String> get() = conversation.recipients.map { it.address }
}

/**
 * Rules-first sorting of threads into inbox sections. Pure: the OTP detector and the
 * categorizer are passed in. Threads are judged from their snippet (the latest message) and
 * sender, which is cheap enough to run over the whole inbox on every change.
 */
object InboxClassifier {

    fun classify(
        conversation: Conversation,
        detect: (String, String?) -> OtpMatch?,
        threshold: Float,
        categorize: (MessageInput) -> MessageCategory,
    ): Classification {
        val sender = conversation.recipients.firstOrNull()?.address
        val code = detect(conversation.snippet, sender)?.takeIf { it.confidence >= threshold }?.code
        val category = when {
            code != null -> MessageCategory.Otp
            // A group MMS is people talking; services never text a group.
            conversation.isGroup -> MessageCategory.Personal
            else -> categorize(
                MessageInput(
                    body = conversation.snippet,
                    sender = sender,
                    senderIsContact = conversation.recipients.any { it.displayName != null },
                    timestampMillis = conversation.dateMillis,
                ),
            )
        }
        return Classification(code, category)
    }

    /**
     * Whether [item] belongs under [filter]. "All" hides likely spam unless the user pinned it
     * (a pin is an explicit "this matters").
     */
    fun matches(item: InboxItem, filter: InboxFilter): Boolean = when (filter.category) {
        null -> !item.isSpam || item.isPinned
        else -> item.category == filter.category
    }

    fun filter(items: List<InboxItem>, filter: InboxFilter): List<InboxItem> = items.filter { matches(it, filter) }

    /** The chips worth showing: All, plus every section that has at least one thread. */
    fun available(items: List<InboxItem>): List<InboxFilter> {
        val present = items.mapTo(HashSet()) { it.category }
        return InboxFilter.entries.filter { it.category == null || it.category in present }
    }

    /** The chip actually in effect: one that emptied out falls back to All. */
    fun effective(selected: InboxFilter, available: List<InboxFilter>): InboxFilter =
        if (selected in available) selected else InboxFilter.All
}

/**
 * Remembers classifications by thread id and latest message time, so only threads with a new
 * message are classified again. Not thread-safe: use it from one coroutine.
 */
class ClassificationCache {
    private val entries = HashMap<Long, Pair<Long, Classification>>()

    val size: Int get() = entries.size

    fun get(conversation: Conversation, compute: (Conversation) -> Classification): Classification {
        val cached = entries[conversation.threadId]
        if (cached != null && cached.first == conversation.dateMillis) return cached.second
        return compute(conversation).also { entries[conversation.threadId] = conversation.dateMillis to it }
    }

    /** Drops threads that no longer exist. */
    fun retain(threadIds: Set<Long>) {
        entries.keys.retainAll(threadIds)
    }
}
