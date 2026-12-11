package com.essage.app.search

import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.SearchHit

/** A slice of a message around its match, with the match positions inside the slice. */
data class Excerpt(val text: String, val matches: List<IntRange>)

/** One thread's worth of message hits, newest hit first. */
data class SearchGroup(
    val threadId: Long,
    val title: String,
    val hits: List<SearchHit>,
    /** The listed business the thread is with. */
    val brand: Brand? = null,
) {
    val newestMillis: Long get() = hits.firstOrNull()?.message?.dateMillis ?: 0L
}

/**
 * Text with Persian and Arabic spellings made equal, the way the message search in
 * core:telephony (`SearchFold`, internal there) folds them: Arabic yeh and kaf become the
 * Persian letters, Persian and Arabic digits become 0-9, and zero-width non-joiners are dropped.
 * Keeps where each folded character came from, so matches map back onto the original text.
 */
internal class FoldedText private constructor(val text: String, private val origin: IntArray) {

    /** The span of the original text that the folded span [from] until [to] was made from. */
    fun original(from: Int, to: Int): IntRange = origin[from] until (origin[to - 1] + 1)

    companion object {
        private const val ZWNJ = '\u200C'
        private const val ARABIC_YEH = '\u064A'
        private const val PERSIAN_YEH = '\u06CC'
        private const val ARABIC_KAF = '\u0643'
        private const val PERSIAN_KAF = '\u06A9'
        private const val ARABIC_INDIC_ZERO = '\u0660'
        private const val PERSIAN_ZERO = '\u06F0'

        /** [text] folded; the result has no more characters than [text]. */
        fun of(text: String): FoldedText {
            val out = StringBuilder(text.length)
            val origin = IntArray(text.length)
            text.forEachIndexed { i, c ->
                val folded = when (c) {
                    ZWNJ -> null
                    ARABIC_YEH -> PERSIAN_YEH
                    ARABIC_KAF -> PERSIAN_KAF
                    in ARABIC_INDIC_ZERO..(ARABIC_INDIC_ZERO + 9) -> '0' + (c - ARABIC_INDIC_ZERO)
                    in PERSIAN_ZERO..(PERSIAN_ZERO + 9) -> '0' + (c - PERSIAN_ZERO)
                    else -> c
                }
                if (folded != null) {
                    origin[out.length] = i
                    out.append(folded)
                }
            }
            return FoldedText(out.toString(), origin)
        }

        /** Just the folded string. */
        fun fold(text: String): String = of(text).text
    }
}

/** Pure text work behind search: where matches are, what to show, how to group. */
object SearchText {
    const val ELLIPSIS = "…"

    /**
     * Every case-insensitive, non-overlapping occurrence of [query] in [text], in order, with
     * Arabic and Persian spellings (yeh, kaf, digits, ZWNJ) counting as equal. Ranges are in
     * [text]'s own positions. Blank queries match nothing.
     */
    fun ranges(text: String, query: String): List<IntRange> {
        val needle = FoldedText.fold(query.trim())
        if (needle.isEmpty() || needle.length > text.length) return emptyList()
        val folded = FoldedText.of(text)
        val haystack = folded.text
        val out = ArrayList<IntRange>()
        var from = 0
        while (from <= haystack.length - needle.length) {
            val at = haystack.indexOf(needle, startIndex = from, ignoreCase = true)
            if (at < 0) break
            out += folded.original(at, at + needle.length)
            from = at + needle.length
        }
        return out
    }

    /**
     * At most about [maxChars] of [text] on one line, positioned so the first match sits a little
     * after the start (some lead-in for context). Line breaks become spaces; cut ends get "…".
     * Without a match it is simply the start of the text.
     */
    fun excerpt(text: String, query: String, maxChars: Int = 120, leadIn: Int = 32): Excerpt {
        val flat = text.replace('\n', ' ').replace('\r', ' ')
        val all = ranges(flat, query)
        if (flat.length <= maxChars) return Excerpt(flat, all)

        val first = all.firstOrNull()
        var start = if (first == null) 0 else (first.first - leadIn).coerceAtLeast(0)
        // Don't start mid-word when a space is close by.
        if (start > 0) {
            val space = flat.indexOf(' ', start)
            if (space in start until (first?.first ?: start) && space - start < 12) start = space + 1
        }
        // No backfilling toward the start when the match is near the end: the row shows only a few
        // lines, and an earlier start pushes the match past them (behind the ellipsis).
        val end = (start + maxChars).coerceAtMost(flat.length)

        val prefix = if (start > 0) ELLIPSIS else ""
        val suffix = if (end < flat.length) ELLIPSIS else ""
        val shift = prefix.length - start
        val inside = all
            .filter { it.first >= start && it.last < end }
            .map { (it.first + shift)..(it.last + shift) }
        return Excerpt(prefix + flat.substring(start, end) + suffix, inside)
    }

    /** Groups hits by thread; threads ordered by their newest hit, hits newest first. */
    fun group(hits: List<SearchHit>): List<SearchGroup> =
        hits.groupBy { it.threadId }
            .map { (threadId, threadHits) ->
                val sorted = threadHits.sortedByDescending { it.message.dateMillis }
                SearchGroup(threadId, sorted.first().title, sorted)
            }
            .sortedByDescending { it.newestMillis }

    /**
     * Threads whose name or any address matches [query]. Numbers match on their digits, so
     * "555 01" finds "+1 (555) 0100"; Persian digits and a leading national zero are fine too.
     */
    fun matchConversations(conversations: List<Conversation>, query: String): List<Conversation> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()
        val folded = FoldedText.fold(needle)
        if (folded.isEmpty()) return emptyList()
        val digits = asciiDigits(needle)
        // A national-format query ("0912 345 6789") drops its trunk zero: addresses are +98 912...
        val local = if (digits.startsWith("0") && digits.length - 1 >= MIN_DIGITS) digits.drop(1) else digits
        val numeric = digits.length >= MIN_DIGITS && needle.all { it.isDigit() || it in PHONE_PUNCTUATION }
        return conversations.filter { conversation ->
            FoldedText.fold(conversation.title).contains(folded, ignoreCase = true) ||
                conversation.recipients.any { recipient ->
                    FoldedText.fold(recipient.address).contains(folded, ignoreCase = true) ||
                        (numeric && asciiDigits(recipient.address).contains(local))
                }
        }
    }

    /** Only the digits of [text], Persian and Arabic-Indic ones turned into 0-9. */
    private fun asciiDigits(text: String): String = buildString {
        for (c in text) if (c.isDigit()) append(c.digitToInt().digitToChar())
    }

    private const val MIN_DIGITS = 3
    private const val PHONE_PUNCTUATION = "+-() ."
}
