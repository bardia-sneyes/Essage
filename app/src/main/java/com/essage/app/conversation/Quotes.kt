package com.essage.app.conversation

/**
 * Replies to a specific message travel as plain text, so they read well on any phone:
 *
 * ```
 * > The first words of the message being answered…
 * The reply
 * ```
 *
 * Essage folds that first line back into a quote above the reply and links it to the message it
 * came from when that message is still in the thread.
 */
object Quotes {
    /** Longest quoted snippet, in characters, before it is cut with an ellipsis. */
    const val MAX_SNIPPET = 80

    private const val MARK = "> "
    private const val ELLIPSIS = '…'

    /** A quoted first line and the reply under it; [replyStart] is where the reply begins in the body. */
    data class Parsed(val quote: String, val reply: String, val replyStart: Int)

    /** What a reply quotes of [body]: one line, its own quote left out, cut at [MAX_SNIPPET]. */
    fun snippet(body: String): String {
        val own = parse(body)?.reply ?: body
        val flat = own.trim().replace(WHITESPACE, " ")
        if (flat.length <= MAX_SNIPPET) return flat
        // Never end on half an emoji: a lone high surrogate would send a replacement character.
        val cut = flat.take(MAX_SNIPPET).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }
        // End on a word when there is one close by.
        val space = cut.lastIndexOf(' ')
        val head = if (space >= MAX_SNIPPET * 2 / 3) cut.substring(0, space) else cut
        return head.trimEnd() + ELLIPSIS
    }

    /** The text that goes out: the quote line, then [reply]. */
    fun compose(snippet: String, reply: String): String = MARK + snippet + "\n" + reply

    /** Splits a body that opens with a quote line; null for any other body. */
    fun parse(body: String): Parsed? {
        if (!body.startsWith(MARK)) return null
        val newline = body.indexOf('\n')
        if (newline < 0) return null
        val quote = body.substring(MARK.length, newline).trim()
        val reply = body.substring(newline + 1)
        if (quote.isEmpty() || reply.isBlank()) return null
        return Parsed(quote, reply, newline + 1)
    }

    /** Whether [quote] was taken from [body] (whitespace and a cut-off ending forgiven). */
    fun quotes(quote: String, body: String): Boolean {
        val wanted = wanted(quote) ?: return false
        return comparable(body).startsWith(wanted)
    }

    /**
     * [quote] as [quotes] compares it, or null when it is too short to point at anything. Work out
     * once per quote, then test many messages with [comparable] and `startsWith`.
     */
    fun wanted(quote: String): String? = normalize(quote.trimEnd(ELLIPSIS, '.')).takeIf { it.length >= 2 }

    /** [body] as [quotes] compares it: its own quote line left out, whitespace and case folded. */
    fun comparable(body: String): String = normalize(parse(body)?.reply ?: body)

    private fun normalize(text: String): String = text.trim().replace(WHITESPACE, " ").lowercase()

    private val WHITESPACE = Regex("\\s+")
}
