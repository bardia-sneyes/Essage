package com.essage.app.inbox

import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SpamFilter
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
    /** Unsent composer text of this thread; the row shows it in place of the last message. */
    val draft: String? = null,
    /** When [draft] was last edited. */
    val draftMillis: Long? = null,
) {
    val threadId: Long get() = conversation.threadId

    /** Where the row sorts and the time it shows: the latest message, or a newer draft. */
    val sortMillis: Long get() = maxOf(conversation.dateMillis, draftMillis ?: Long.MIN_VALUE)
    val isSpam: Boolean get() = category == MessageCategory.Spam
    val addresses: List<String> get() = conversation.recipients.map { it.address }
}

/**
 * Rules-first sorting of threads into inbox sections. Pure: the OTP detector, the categorizer
 * and the user's spam lists are passed in. Threads are judged from their snippet (the latest
 * message) and sender, which is cheap enough to run over the whole inbox on every change.
 *
 * A sender on the spam numbers list (and not on the allow list) is spam even when the snippet
 * reads like a one-time code; the spam words and the allow list are applied by `categorize`.
 */
object InboxClassifier {

    fun classify(
        conversation: Conversation,
        detect: (String, String?) -> OtpMatch?,
        threshold: Float,
        categorize: (MessageInput) -> MessageCategory,
        spam: SpamFilter = SpamFilter.EMPTY,
    ): Classification {
        val sender = conversation.recipients.firstOrNull()?.address
        val listed = !conversation.isGroup && spam.allowedEntry(sender) == null && spam.listedEntry(sender) != null
        val code = if (listed) null else detect(conversation.snippet, sender)?.takeIf { it.confidence >= threshold }?.code
        val category = when {
            listed -> MessageCategory.Spam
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
     * (a pin is an explicit "this matters"). With [hideCodes] it also leaves out threads whose
     * latest message is a one-time code (again unless pinned or holding a draft); they still show
     * under Codes.
     */
    fun matches(item: InboxItem, filter: InboxFilter, hideCodes: Boolean = false): Boolean = when (filter.category) {
        null -> (!item.isSpam || item.isPinned) &&
            !(hideCodes && item.category == MessageCategory.Otp && !item.isPinned && item.draft == null)
        else -> item.category == filter.category
    }

    fun filter(items: List<InboxItem>, filter: InboxFilter, hideCodes: Boolean = false): List<InboxItem> =
        items.filter { matches(it, filter, hideCodes) }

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
 * message are classified again. [get]'s `rules` is whatever else the result depends on (the
 * spam lists): a different instance re-classifies every thread. Not thread-safe: use it from
 * one coroutine.
 */
class ClassificationCache {
    private class Entry(val dateMillis: Long, val rules: Any?, val value: Classification)

    private val entries = HashMap<Long, Entry>()

    val size: Int get() = entries.size

    fun get(conversation: Conversation, compute: (Conversation) -> Classification): Classification =
        get(conversation, null, compute)

    fun get(conversation: Conversation, rules: Any?, compute: (Conversation) -> Classification): Classification {
        val cached = entries[conversation.threadId]
        if (cached != null && cached.dateMillis == conversation.dateMillis && cached.rules === rules) return cached.value
        return compute(conversation).also { entries[conversation.threadId] = Entry(conversation.dateMillis, rules, it) }
    }

    /** Drops threads that no longer exist. */
    fun retain(threadIds: Set<Long>) {
        entries.keys.retainAll(threadIds)
    }
}
