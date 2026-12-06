package com.essage.core.intelligence

/**
 * A short summary of a conversation.
 *
 * @param text one line meant for a thread header or notification, at most the summarizer's limit.
 * @param keyFacts the most useful extractions (dates, amounts, tracking numbers, codes…), newest first.
 * @param messageIndices indices into the summarised list of the messages quoted in [text], in order.
 */
data class ThreadSummary(
    val text: String,
    val keyFacts: List<Extraction>,
    val messageIndices: List<Int>,
)

/** Summarises a conversation. Implementations may be extractive rules or an on-device model. */
interface Summarizer {
    /** @return null when the thread is too short or empty to be worth summarising. */
    fun summarize(messages: List<MessageInput>): ThreadSummary?
}

/**
 * Extractive [Summarizer]: scores recent messages by length, the key information they carry
 * (dates, amounts, tracking numbers, …), recency and questions, then quotes the best few in
 * chronological order. Filler ("ok", "lol", "مرسی") is never picked.
 */
class ExtractiveSummarizer(
    private val extractor: Extractor = RuleExtractor(),
    /** Threads with fewer messages are not summarised. */
    private val minMessages: Int = 6,
    private val maxChars: Int = 200,
    private val window: Int = 30,
    private val maxQuotes: Int = 3,
) : Summarizer {

    private class Scored(val index: Int, val score: Float, val snippet: String, val facts: List<Extraction>)

    override fun summarize(messages: List<MessageInput>): ThreadSummary? {
        if (messages.size < minMessages) return null
        val ordered = messages.withIndex().sortedWith(compareBy({ it.value.timestampMillis }, { it.index }))
        val recent = ordered.takeLast(window)
        val n = recent.size
        val scored = ArrayList<Scored>()
        recent.forEachIndexed { pos, (index, m) ->
            val body = m.body.replace(Regex("\\s+"), " ").trim()
            if (body.isEmpty()) return@forEachIndexed
            val t = TextNormalizer.normalize(body)
            val words = t.split(' ').count { w -> w.any { it.isLetterOrDigit() } }
            if (TRIVIAL.matches(t) || words < 2) return@forEachIndexed
            val facts = extractor.extract(body, m.sender)
            var s = minOf(words, 30) / 30f
            for (f in facts) s += FACT_WEIGHT[f.type] ?: 0f
            s += 0.8f * (pos + 1) / n
            if ('?' in t) s += 0.3f
            val prefix = if (m.isIncoming) "" else "You: "
            scored.add(Scored(index, s, prefix + truncate(body, 90), facts))
        }
        if (scored.isEmpty()) return null

        val picked = ArrayList<Scored>()
        var length = 0
        for (c in scored.sortedByDescending { it.score }) {
            if (picked.size >= maxQuotes) break
            val add = c.snippet.length + if (picked.isEmpty()) 0 else SEPARATOR.length
            if (length + add > maxChars) continue
            picked.add(c)
            length += add
        }
        if (picked.isEmpty()) {
            val best = scored.maxByOrNull { it.score }!!
            picked.add(Scored(best.index, best.score, truncate(best.snippet, maxChars), best.facts))
        }
        val chosen = picked.sortedBy { s -> recent.indexOfFirst { it.index == s.index } }
        val facts = scored.asReversed().flatMap { it.facts }
            .filter { it.type in KEY_FACT_TYPES }
            .distinctBy { it.type to it.value }
            .take(5)
        return ThreadSummary(chosen.joinToString(SEPARATOR) { it.snippet }, facts, chosen.map { it.index })
    }

    private fun truncate(s: String, max: Int): String =
        if (s.length <= max) s else s.substring(0, max - 1).trimEnd() + "…"

    companion object {
        const val SEPARATOR = " · "

        private val FACT_WEIGHT = mapOf(
            ExtractionType.DateTime to 0.9f,
            ExtractionType.Amount to 0.8f,
            ExtractionType.TrackingNumber to 0.8f,
            ExtractionType.PhoneNumber to 0.4f,
            ExtractionType.Otp to 0.3f,
            ExtractionType.Url to 0.3f,
            ExtractionType.Email to 0.3f,
            ExtractionType.AccountNumber to 0.3f,
        )

        /** One-time codes are left out on purpose: a summary is shown in places a code should not be. */
        private val KEY_FACT_TYPES = setOf(
            ExtractionType.DateTime, ExtractionType.Amount, ExtractionType.TrackingNumber,
            ExtractionType.PhoneNumber, ExtractionType.Url,
        )

        private val TRIVIAL = Regex(
            "^[\\s\\p{P}\\p{S}]*(?:ok|okay|k|kk|lol|haha+|yes|no|ya|yeah|yep|nope|sure|thanks|thank you|thx|ty|cool|nice|" +
                "great|np|mhm|hmm+|مرسی|ممنون|باشه|اوکی|اره|نه|بله|خیر|عالی|اوک)?[\\s\\p{P}\\p{S}]*$",
        )
    }
}
