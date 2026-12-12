package com.essage.app.inbox

import androidx.annotation.StringRes
import com.essage.app.R
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SenderHistory
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.StopAds
import com.essage.core.otp.OtpMatch
import com.essage.app.util.Addresses
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.ThreadSample

/** The smart inbox chips, in display order. [category] null means "everything but spam". */
enum class InboxFilter(@StringRes val label: Int, val category: MessageCategory?) {
    All(R.string.inbox_filter_all, null),

    /** Threads with unread messages (spam left out, as under All); offered while there are any. */
    Unread(R.string.inbox_filter_unread, null),
    Personal(R.string.inbox_filter_personal, MessageCategory.Personal),
    Codes(R.string.inbox_filter_codes, MessageCategory.Otp),
    Transactions(R.string.inbox_filter_transactions, MessageCategory.Transaction),
    Deliveries(R.string.inbox_filter_deliveries, MessageCategory.Delivery),
    Promotions(R.string.inbox_filter_promotions, MessageCategory.Promotion),
    Alerts(R.string.inbox_filter_alerts, MessageCategory.Alert),
    Spam(R.string.inbox_filter_spam, MessageCategory.Spam),
}

/** What the classifier decided for one thread; cached per (thread, latest message time). */
data class Classification(
    /** The code in the latest message, if it reads like a one-time code. */
    val code: String?,
    val category: MessageCategory,
    /** The latest message is hidden by "Hide each message"; the row shows [preview] or a note in its place. */
    val hidden: Boolean = false,
    /**
     * When [hidden]: the newest message of the thread that is not hidden, which the row shows and
     * sorts by in place of the hidden one. Null shows the note at the hidden message's time.
     */
    val preview: Preview? = null,
)

/** A message a row shows in place of the thread's hidden latest one. */
data class Preview(val text: String, val dateMillis: Long)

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
    /**
     * The latest message is hidden by "Hide each message": [conversation]'s snippet and date are
     * those of the newest message that is not hidden ([latestMillis] set), or a note instead.
     */
    val hidden: Boolean = false,
    /** The thread's real latest-message time when [conversation] shows an earlier message; else null. */
    val latestMillis: Long? = null,
    /**
     * When [hidden]: the latest message's own text, for the Spam section ([revealed]). Kept out of
     * [conversation], which the widget and the saved inbox read.
     */
    val hiddenText: String? = null,
) {
    val threadId: Long get() = conversation.threadId

    /** Where the row sorts and the time it shows: the latest message, or a newer draft. */
    val sortMillis: Long get() = maxOf(conversation.dateMillis, draftMillis ?: Long.MIN_VALUE)
    val isSpam: Boolean get() = category == MessageCategory.Spam
    val addresses: List<String> get() = conversation.recipients.map { it.address }

    /** The other side of a one-to-one thread, who can be blocked or reported; null for a group. */
    val sender: String? get() = if (conversation.isGroup) null else addresses.singleOrNull()?.takeIf { it.isNotBlank() }

    /** The row as the Spam section shows it: the real latest message and its time, nothing held back. */
    fun revealed(): InboxItem = if (hiddenText == null) {
        this
    } else {
        copy(
            conversation = conversation.copy(snippet = hiddenText, dateMillis = latestMillis ?: conversation.dateMillis),
            hidden = false,
            latestMillis = null,
            hiddenText = null,
        )
    }
}

/**
 * Rules-first sorting of threads into inbox sections. Pure: the OTP detector, the categorizer
 * and the user's spam lists are passed in. A thread is judged from its snippet (the latest
 * message) and sender, plus a [ThreadSample] of its last few incoming texts: a saved contact or
 * a thread the user has written in stays Personal, any other thread takes its dominant category.
 *
 * A sender on the spam numbers list (and not on the allow list) is spam even when the snippet
 * reads like a one-time code; the spam words and the allow list are applied by `categorize`.
 *
 * The spam options ([SpamFilter.options]) change two things. "Check saved contacts": a contact's
 * thread whose latest text is spam goes to Spam instead of staying Personal. "Hide each message":
 * a latest text with a filtered word is [Classification.hidden] rather than spam, and a thread
 * only goes to Spam when every text it has from the sender is hidden and the user never wrote.
 */
object InboxClassifier {

    /** How many incoming messages vote on a thread's section. */
    const val RECENT = 5

    /** Newest first: the latest message weighs most, so a long run of older texts is needed to outvote it. */
    private val WEIGHTS = intArrayOf(5, 4, 3, 2, 1)

    /** Someone in the thread is a saved contact. */
    fun isContact(conversation: Conversation): Boolean = conversation.recipients.any { it.displayName != null }

    /**
     * @param recent a look into the thread beyond its snippet (see [ThreadSample]); null judges
     * by the latest message alone.
     */
    fun classify(
        conversation: Conversation,
        detect: (String, String?) -> OtpMatch?,
        threshold: Float,
        categorize: (MessageInput) -> MessageCategory,
        spam: SpamFilter = SpamFilter.EMPTY,
        recent: ThreadSample? = null,
    ): Classification {
        val sender = conversation.recipients.firstOrNull()?.address
        val listed = !conversation.isGroup && spam.allowedEntry(sender) == null && spam.listedEntry(sender) != null
        val code = if (listed) null else detect(conversation.snippet, sender)?.takeIf { it.confidence >= threshold }?.code
        val isContact = isContact(conversation)
        // Who the sender is to the user, for the ad filter: worked out once, and only when it can hide.
        val history by lazy { history(spam, recent, sender) }

        fun input(body: String) = MessageInput(
            body = body,
            sender = sender,
            senderIsContact = isContact,
            timestampMillis = conversation.dateMillis,
            history = if (spam.options.ads == AdsFilter.Off) null else history,
        )

        if (listed) return Classification(null, MessageCategory.Spam)
        // Hidden on its own; when the sample is there, only if the latest text is the sender's.
        val hidden = code == null && spam.hides(input(conversation.snippet)) &&
            (recent == null || recent.incoming.firstOrNull() == conversation.snippet)
        // A group MMS is people talking; services never text a group. The code pill still shows.
        if (conversation.isGroup) return Classification(code, MessageCategory.Personal, hidden)
        if (isContact) {
            // "Check saved contacts": the spam rules and words judge a contact's latest text too.
            if (spam.options.checkContacts && code == null && !hidden &&
                categorize(input(conversation.snippet)) == MessageCategory.Spam
            ) {
                return Classification(null, MessageCategory.Spam)
            }
            // Otherwise a saved contact is a conversation whatever the latest text says.
            return Classification(code, MessageCategory.Personal, hidden)
        }
        if (hidden && recent != null && !recent.hasOutgoing &&
            recent.incoming.filter { it.isNotBlank() }.all { spam.hides(input(it)) }
        ) {
            // Nothing in the thread but hidden texts: the sender only ever sent spam.
            return Classification(null, MessageCategory.Spam, hidden = true)
        }
        return classifyRest(conversation, detect, threshold, categorize, recent, code, ::input).copy(hidden = hidden)
    }

    private fun classifyRest(
        conversation: Conversation,
        detect: (String, String?) -> OtpMatch?,
        threshold: Float,
        categorize: (MessageInput) -> MessageCategory,
        recent: ThreadSample?,
        code: String?,
        input: (String) -> MessageInput,
    ): Classification {
        val sender = conversation.recipients.firstOrNull()?.address
        if (code != null) {
            return Classification(code, if (recent?.hasOutgoing == true) MessageCategory.Personal else MessageCategory.Otp)
        }
        val latest = categorize(input(conversation.snippet))
        // Spam rules judge the latest message, even in a thread the user has answered.
        if (latest == MessageCategory.Spam) return Classification(code, MessageCategory.Spam)
        // A thread the user has written in is a conversation too.
        if (recent?.hasOutgoing == true) return Classification(code, MessageCategory.Personal)

        // The dominant category over the last few incoming texts, newest weighing most.
        val older = recent?.incoming.orEmpty()
            .filter { it.isNotBlank() && it != conversation.snippet }
            .take(RECENT - 1)
        if (older.isEmpty()) return Classification(null, latest)
        val scores = HashMap<MessageCategory, Int>()
        scores.merge(latest, WEIGHTS[0], Int::plus)
        older.forEachIndexed { i, body ->
            var category = detect(body, sender)?.takeIf { it.confidence >= threshold }
                ?.let { MessageCategory.Otp } ?: categorize(input(body))
            // Only the latest message can make a thread spam.
            if (category == MessageCategory.Spam) category = MessageCategory.Promotion
            scores.merge(category, WEIGHTS[i + 1], Int::plus)
        }
        val best = scores.values.max()
        // A tie goes to the latest message.
        val category = if (scores[latest] == best) latest else scores.entries.first { it.value == best }.key
        return Classification(null, category)
    }

    /**
     * The newest of [newestFirst] (a thread's latest messages, newest first) that "Hide each
     * message" leaves showing, as the thread screen judges it: an incoming text with words on the
     * spam list is hidden, anything else (the user's own texts, pictures) shows. Null when every
     * one of them is hidden.
     */
    fun preview(conversation: Conversation, newestFirst: List<Message>, spam: SpamFilter, recent: ThreadSample? = null): Preview? {
        val history = if (spam.options.ads == AdsFilter.Off) {
            null
        } else {
            history(spam, recent ?: sampleOf(newestFirst), conversation.recipients.firstOrNull()?.address)
        }
        fun hidden(m: Message) = m.direction == Direction.Incoming && m.body.isNotBlank() && spam.hides(
            MessageInput(
                body = m.body,
                sender = m.address,
                senderIsContact = conversation.recipients.any { it.displayName != null && Addresses.same(it.address, m.address) },
                timestampMillis = m.dateMillis,
                history = history,
            ),
        )
        val shown = newestFirst.firstOrNull { !hidden(it) } ?: return null
        // An MMS without text shows as an attachment (the row's label for a blank snippet).
        return Preview(shown.body.ifBlank { shown.subject.orEmpty() }, shown.dateMillis)
    }

    /**
     * Who [sender] is to the user, for the ad filter: whether the user has written in the thread,
     * and (for [AdsFilter.Balanced]) whether its recent texts show a service the user uses. Without
     * a [recent] sample the user may have written there: unknown counts as written, so the ad
     * filter hides nothing until the thread has been read. (Listed words don't look at this.)
     */
    fun history(spam: SpamFilter, recent: ThreadSample?, sender: String?): SenderHistory =
        if (recent == null) SenderHistory(replied = true) else spam.history(recent.hasOutgoing, recent.incoming, sender)

    /** A [ThreadSample] read off a thread's latest messages (newest first), for callers that have those. */
    fun sampleOf(newestFirst: List<Message>): ThreadSample = ThreadSample(
        incoming = newestFirst.asSequence()
            .filter { it.direction == Direction.Incoming && it.body.isNotBlank() }
            .take(RECENT)
            .map { it.body }
            .toList(),
        // "11" only tells an advertiser to stop (as the repository counts it).
        hasOutgoing = newestFirst.any { it.direction != Direction.Incoming && (it.isMms || !StopAds.isReply(it.body)) },
    )

    /**
     * Whether [item] belongs under [filter]. "All" hides likely spam unless the user pinned it
     * (a pin is an explicit "this matters"). With [hideCodes] it also leaves out threads whose
     * latest message is a one-time code (again unless pinned or holding a draft); they still show
     * under Codes.
     */
    fun matches(item: InboxItem, filter: InboxFilter, hideCodes: Boolean = false): Boolean = when {
        filter == InboxFilter.Unread -> item.conversation.unreadCount > 0 && (!item.isSpam || item.isPinned)
        filter.category == null -> (!item.isSpam || item.isPinned) &&
            !(hideCodes && item.category == MessageCategory.Otp && !item.isPinned && item.draft == null)
        else -> item.category == filter.category
    }

    fun filter(items: List<InboxItem>, filter: InboxFilter, hideCodes: Boolean = false): List<InboxItem> =
        items.filter { matches(it, filter, hideCodes) }

    /**
     * The chips worth showing: All, Unread while something is unread, plus every section that has
     * at least one thread. A [selected] Unread chip stays even once everything is read, so reading
     * the last thread doesn't throw the list back to All under the user's finger.
     */
    fun available(items: List<InboxItem>, selected: InboxFilter? = null): List<InboxFilter> {
        val present = items.mapTo(HashSet()) { it.category }
        val unread = selected == InboxFilter.Unread || items.any { matches(it, InboxFilter.Unread) }
        return InboxFilter.entries.filter {
            it == InboxFilter.All || (it == InboxFilter.Unread && unread) || (it.category != null && it.category in present)
        }
    }

    /** The chip actually in effect: one that emptied out falls back to All. */
    fun effective(selected: InboxFilter, available: List<InboxFilter>): InboxFilter =
        if (selected in available) selected else InboxFilter.All
}

/**
 * Remembers classifications by thread id and latest message time, so only threads with a new
 * message are classified again. [get]'s `rules` is whatever else the result depends on (the
 * spam lists), compared by equality: a different value (a new rules version) re-classifies every
 * thread. The [ThreadSample] a result was judged from is kept too, so a change of rules judges the
 * thread again from memory ([sample]) instead of reading it from the provider again. A [seed]ed
 * result (saved from an earlier run, or judged from the latest message alone) stands in, via
 * [provisional], until the thread is classified for real. Safe to use from several threads.
 */
class ClassificationCache {
    // isContact is part of the key: saving the sender as a contact must re-classify the thread.
    private class Entry(
        val dateMillis: Long,
        val rules: Any?,
        val value: Classification,
        val isContact: Boolean,
        val sample: ThreadSample? = null,
    )

    private val entries = HashMap<Long, Entry>()

    val size: Int @Synchronized get() = entries.size

    fun get(conversation: Conversation, compute: (Conversation) -> Classification): Classification =
        get(conversation, null, compute)

    fun get(conversation: Conversation, rules: Any?, compute: (Conversation) -> Classification): Classification {
        peek(conversation, rules)?.let { return it }
        return compute(conversation).also { put(conversation, rules, it) }
    }

    /** The remembered result, or null when the thread needs classifying again. */
    @Synchronized
    fun peek(conversation: Conversation, rules: Any?): Classification? {
        val cached = entries[conversation.threadId] ?: return null
        return if (cached.dateMillis == conversation.dateMillis && cached.rules == rules &&
            cached.isContact == InboxClassifier.isContact(conversation)
        ) {
            cached.value
        } else {
            null
        }
    }

    /** Remembers a real result; [sample] is what it was judged from, kept for [sample]. */
    @Synchronized
    fun put(conversation: Conversation, rules: Any?, value: Classification, sample: ThreadSample? = null) {
        entries[conversation.threadId] = Entry(conversation.dateMillis, rules, value, InboxClassifier.isContact(conversation), sample)
    }

    /** What the thread's latest message was last judged from, or null when it was never read (or has a newer message). */
    @Synchronized
    fun sample(conversation: Conversation): ThreadSample? {
        val cached = entries[conversation.threadId] ?: return null
        return if (cached.dateMillis == conversation.dateMillis) cached.sample else null
    }

    /** Remembers a stand-in result; it never replaces a real one for the same message. */
    @Synchronized
    fun seed(conversation: Conversation, value: Classification) {
        val cached = entries[conversation.threadId]
        if (cached != null && cached.dateMillis == conversation.dateMillis) return
        entries[conversation.threadId] = Entry(conversation.dateMillis, Provisional, value, InboxClassifier.isContact(conversation))
    }

    /** Any result for this thread's latest message, real or stand-in, whatever rules it was judged by. */
    @Synchronized
    fun provisional(conversation: Conversation): Classification? {
        val cached = entries[conversation.threadId] ?: return null
        return if (cached.dateMillis == conversation.dateMillis) cached.value else null
    }

    /** Drops threads that no longer exist. */
    @Synchronized
    fun retain(threadIds: Set<Long>) {
        entries.keys.retainAll(threadIds)
    }

    private object Provisional
}
