package com.essage.core.intelligence

/** What a message (or a whole conversation) is about. */
enum class MessageCategory {
    /** A person writing to the user. */
    Personal,

    /** One-time / verification codes. */
    Otp,

    /** Bank debits/credits, card payments, transfers, balances. */
    Transaction,

    /** Shipping, courier and tracking updates. */
    Delivery,

    /** Marketing: offers, discounts, newsletters with STOP/unsubscribe hints. */
    Promotion,

    /** Service notifications that are none of the above (reminders, account and bill notices). */
    Alert,

    /** Likely scam or phishing. */
    Spam,
}

/**
 * @param confidence 0..1, how sure the categorizer is.
 * @param reasons short machine-readable tags explaining the decision, e.g. `"otp"`,
 *  `"contact"`, `"transaction:debited"`, `"spam-link:shortener"`. Useful for debugging and tests.
 */
data class CategoryResult(
    val category: MessageCategory,
    val confidence: Float,
    val reasons: List<String>,
)

/** Assigns a [MessageCategory]. Implementations may be rule based or backed by an on-device model. */
interface Categorizer {

    fun categorize(input: MessageInput): CategoryResult

    /**
     * Categorises a conversation from its recent messages, newest weighted most. Only incoming
     * messages vote; [messages] may be in any order (sorted by [MessageInput.timestampMillis],
     * falling back to list order).
     */
    fun categorizeThread(messages: List<MessageInput>, recent: Int = 8): CategoryResult =
        ThreadCategorization.vote(messages, recent) { categorize(it) }
}

/** Shared weighted-vote implementation for [Categorizer.categorizeThread]. */
object ThreadCategorization {

    /** Weight of each older message relative to the next newer one. */
    const val DECAY = 0.6f

    fun vote(
        messages: List<MessageInput>,
        recent: Int,
        categorize: (MessageInput) -> CategoryResult,
    ): CategoryResult {
        val ordered = messages.withIndex()
            .sortedWith(compareBy({ it.value.timestampMillis }, { it.index }))
            .map { it.value }
        val incoming = ordered.filter { it.isIncoming && it.body.isNotBlank() }.takeLast(recent.coerceAtLeast(1))
        if (incoming.isEmpty()) {
            return CategoryResult(MessageCategory.Personal, 0.3f, listOf("thread:no-incoming"))
        }
        if (incoming.last().senderIsContact) {
            return CategoryResult(MessageCategory.Personal, 0.95f, listOf("thread:contact"))
        }
        val totals = HashMap<MessageCategory, Float>()
        var weight = 1f
        var weightSum = 0f
        // Newest first.
        for (m in incoming.asReversed()) {
            val r = categorize(m)
            totals[r.category] = (totals[r.category] ?: 0f) + weight * r.confidence
            weightSum += weight
            weight *= DECAY
        }
        // The user writing back suggests a conversation with a person rather than a service.
        val outgoing = ordered.count { !it.isIncoming }
        val sender = incoming.last().senderKind
        if (outgoing >= 2 && sender != SenderKind.Alphanumeric && sender != SenderKind.ShortCode) {
            totals[MessageCategory.Personal] = (totals[MessageCategory.Personal] ?: 0f) + 0.3f * weightSum
        }
        val best = totals.maxByOrNull { it.value }!!
        val reasons = totals.entries.sortedByDescending { it.value }
            .map { "thread:${it.key.name.lowercase()}=" + String.format(java.util.Locale.ROOT, "%.2f", it.value / weightSum) }
        return CategoryResult(best.key, (best.value / weightSum).coerceIn(0f, 1f), reasons)
    }
}
