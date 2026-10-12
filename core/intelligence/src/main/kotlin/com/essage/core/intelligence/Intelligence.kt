package com.essage.core.intelligence

/** Everything the app shows for one message. */
data class MessageInsights(
    val category: CategoryResult,
    val extractions: List<Extraction>,
    val replies: List<String>,
)

/**
 * A bundle of the four pluggable engines. Construct one with model-backed implementations to
 * replace any of the rule-based defaults; unspecified engines keep their defaults.
 */
class MessageIntelligence(
    val extractor: Extractor = RuleExtractor(),
    val categorizer: Categorizer = RuleCategorizer(extractor),
    val replySuggester: ReplySuggester = RuleReplySuggester(categorizer),
    val summarizer: Summarizer = ExtractiveSummarizer(extractor),
) {
    fun categorize(input: MessageInput): CategoryResult = categorizer.categorize(input)

    fun categorizeThread(messages: List<MessageInput>): CategoryResult = categorizer.categorizeThread(messages)

    fun extract(body: String, sender: String? = null): List<Extraction> = extractor.extract(body, sender)

    fun suggestReplies(input: MessageInput, category: MessageCategory? = null): List<String> =
        replySuggester.suggest(input, category)

    fun summarize(messages: List<MessageInput>): ThreadSummary? = summarizer.summarize(messages)

    /** Category, extractions and (for personal messages) reply suggestions in one call. */
    fun analyze(input: MessageInput): MessageInsights {
        val category = categorizer.categorize(input)
        return MessageInsights(
            category = category,
            extractions = extractor.extract(input.body, input.sender),
            replies = replySuggester.suggest(input, category.category),
        )
    }
}

/**
 * Process-wide entry point with the on-device rule-based defaults. Call [install] at startup to
 * swap in other engines (e.g. an on-device model) without touching callers.
 */
object Intelligence {

    @Volatile
    var engine: MessageIntelligence = MessageIntelligence()
        private set

    fun install(engine: MessageIntelligence) {
        this.engine = engine
    }

    fun categorize(input: MessageInput): CategoryResult = engine.categorize(input)

    fun categorizeThread(messages: List<MessageInput>): CategoryResult = engine.categorizeThread(messages)

    fun extract(body: String, sender: String? = null): List<Extraction> = engine.extract(body, sender)

    fun suggestReplies(input: MessageInput, category: MessageCategory? = null): List<String> =
        engine.suggestReplies(input, category)

    fun summarize(messages: List<MessageInput>): ThreadSummary? = engine.summarize(messages)

    fun analyze(input: MessageInput): MessageInsights = engine.analyze(input)
}
