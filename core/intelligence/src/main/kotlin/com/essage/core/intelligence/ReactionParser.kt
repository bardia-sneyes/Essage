package com.essage.core.intelligence

/**
 * A tapback sent over SMS. Phones without rich messaging get these as plain text, such as
 * `Liked “see you at 8”` or `Reacted 😂 to “see you at 8”`.
 *
 * @param emoji the reaction.
 * @param quoted the message it points at, as quoted (without the quote marks, and without the
 * trailing ellipsis when [truncated]).
 * @param removed true for the "Removed a like from ..." forms.
 * @param truncated the sender cut a long quote short (iPhone ends it with an ellipsis), so the
 * target only has to start with [quoted].
 */
data class Reaction(
    val emoji: String,
    val quoted: String,
    val removed: Boolean = false,
    val truncated: Boolean = false,
)

/**
 * Recognises the reaction fallback texts of iPhone (English) and Google Messages. Pure.
 *
 * Persian iPhone forms are not handled: their wording changed between iOS releases and could
 * not be confirmed, and a wrong guess would hide ordinary messages.
 */
object ReactionParser {
    private const val OPEN = "\"“„‟«"
    private const val CLOSE = "\"”“»"

    /** iPhone verbs and their emoji. */
    private val verbs = linkedMapOf(
        "liked" to "👍",
        "loved" to "❤️",
        "disliked" to "👎",
        "laughed at" to "😂",
        "emphasized" to "‼️",
        "questioned" to "❓",
    )

    /** What iPhone names the reaction in "Removed a like from ...". */
    private val removedNouns = linkedMapOf(
        "like" to "👍",
        "heart" to "❤️",
        "love" to "❤️",
        "dislike" to "👎",
        "laugh" to "😂",
        "haha" to "😂",
        "emphasis" to "‼️",
        "exclamation mark" to "‼️",
        "question mark" to "❓",
        "question" to "❓",
    )

    private val quote = "[$OPEN]([\\s\\S]*)[$CLOSE]\\s*$"
    private val verbRegex = Regex(
        "^(${verbs.keys.joinToString("|")})\\s+$quote",
        RegexOption.IGNORE_CASE,
    )
    private val removedNounRegex = Regex(
        "^Removed an?\\s+(${removedNouns.keys.joinToString("|") { Regex.escape(it) }})\\s+from\\s+$quote",
        RegexOption.IGNORE_CASE,
    )

    /** `Reacted 😂 to “…”` and Google's bare `😂 to “…”`. */
    private val reactedRegex = Regex("^(?:Reacted\\s+(?:with\\s+)?)?(\\S+)\\s+to\\s+$quote", RegexOption.IGNORE_CASE)

    /** `Removed 😂 from “…”`, `Removed a 😂 from “…”`, `Removed a 😂 reaction from “…”`. */
    private val removedEmojiRegex = Regex(
        "^Removed\\s+(?:an?\\s+)?(\\S+)(?:\\s+reaction)?\\s+from\\s+$quote",
        RegexOption.IGNORE_CASE,
    )

    fun parse(body: String): Reaction? {
        val text = body.trim()
        if (text.length < 5 || text.length > 2_000) return null
        // Every form quotes the target between quote marks: most texts have none, and skip the regexes.
        if (text.none { it in OPEN || it in CLOSE }) return null
        verbRegex.find(text)?.let { m ->
            val emoji = verbs[m.groupValues[1].lowercase()] ?: return null
            return build(emoji, m.groupValues[2], removed = false)
        }
        removedNounRegex.find(text)?.let { m ->
            val emoji = removedNouns[m.groupValues[1].lowercase()] ?: return null
            return build(emoji, m.groupValues[2], removed = true)
        }
        reactedRegex.find(text)?.let { m ->
            if (isEmoji(m.groupValues[1])) return build(m.groupValues[1], m.groupValues[2], removed = false)
        }
        removedEmojiRegex.find(text)?.let { m ->
            if (isEmoji(m.groupValues[1])) return build(m.groupValues[1], m.groupValues[2], removed = true)
        }
        return null
    }

    private fun build(emoji: String, rawQuote: String, removed: Boolean): Reaction? {
        var q = rawQuote.trim()
        var truncated = false
        for (ellipsis in listOf("…", "...")) {
            if (q.endsWith(ellipsis)) {
                q = q.removeSuffix(ellipsis).trimEnd()
                truncated = true
                break
            }
        }
        if (q.isEmpty()) return null
        return Reaction(emoji, q, removed, truncated)
    }

    /** A short token with no letters or digits: an emoji, possibly with modifiers or a ZWJ sequence. */
    private fun isEmoji(token: String): Boolean {
        if (token.isEmpty() || token.length > 16) return false
        var i = 0
        while (i < token.length) {
            val cp = token.codePointAt(i)
            if (cp < 0x80) return false // ASCII is not an emoji
            if (Character.isLetterOrDigit(cp)) return false
            i += Character.charCount(cp)
        }
        return true
    }

    /** Previews already worked out, by text: the inbox asks again for every thread on every refresh. */
    private val previews = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > PREVIEW_CACHE
    }
    private const val PREVIEW_CACHE = 256
    private const val NO_PREVIEW = ""

    /** The inbox line for a reaction text ("Reacted 👍 to “see you at 8”"), or null for any other text. */
    fun preview(body: String): String? {
        val known = synchronized(previews) { previews[body] }
        if (known != null) return known.ifEmpty { null }
        val r = parse(body)
        val ellipsis = if (r?.truncated == true) "…" else ""
        val line = when {
            r == null -> null
            r.removed -> "Removed ${r.emoji} from “${r.quoted}$ellipsis”"
            else -> "Reacted ${r.emoji} to “${r.quoted}$ellipsis”"
        }
        synchronized(previews) { previews[body] = line ?: NO_PREVIEW }
        return line
    }

    /** Whether [body] is exactly the quoted text (or, for a truncated quote, starts with it). */
    fun matches(body: String, reaction: Reaction): Boolean = matchesNormalized(normalize(body), normalize(reaction.quoted), reaction)

    private fun matchesNormalized(text: String, wanted: String, reaction: Reaction): Boolean =
        if (reaction.truncated) text.startsWith(wanted) else text == wanted

    private fun normalize(s: String): String = buildString {
        var space = false
        for (ch in s.trim()) {
            if (ch.isWhitespace()) {
                space = true
                continue
            }
            if (space && isNotEmpty()) append(' ')
            space = false
            append(
                when (ch) {
                    '’', '‘' -> '\''
                    '“', '”', '„', '‟' -> '"'
                    else -> ch
                },
            )
        }
    }

    // region Thread resolution

    /** One message as the resolver sees it. [reactor] says who sent it (an address, or "me"). */
    data class Entry(val body: String, val reactor: String)

    /** An emoji with how many people reacted with it. */
    data class Chip(val emoji: String, val count: Int)

    /**
     * @param chips reactions per target index, in the order they first appeared.
     * @param hidden indices of reaction messages that were folded into a target.
     */
    data class Resolved(
        val chips: Map<Int, List<Chip>>,
        val hidden: Set<Int>,
    ) {
        companion object {
            val NONE = Resolved(emptyMap(), emptySet())
        }
    }

    /**
     * Folds the reaction messages of a thread ([entries] oldest first) onto their targets: the
     * most recent earlier message whose text equals the quote (a prefix match for truncated
     * quotes). A reaction without a target stays a normal message. A person has one reaction
     * per target: a newer one replaces the older. "Removed" takes theirs away again.
     */
    fun resolve(entries: List<Entry>): Resolved {
        val parsed = entries.map { parse(it.body) }
        if (parsed.all { it == null }) return Resolved.NONE
        val hidden = HashSet<Int>()
        // Each body is normalised at most once, and only when some reaction looks at it.
        val normalized = arrayOfNulls<String>(entries.size)
        // target index -> reactor -> emoji (insertion order = first appearance)
        val byTarget = LinkedHashMap<Int, LinkedHashMap<String, String>>()
        for (i in entries.indices) {
            val reaction = parsed[i] ?: continue
            var target = -1
            val wanted = normalize(reaction.quoted)
            for (j in i - 1 downTo 0) {
                if (parsed[j] != null) continue
                val text = normalized[j] ?: normalize(entries[j].body).also { normalized[j] = it }
                if (matchesNormalized(text, wanted, reaction)) {
                    target = j
                    break
                }
            }
            if (target < 0) continue
            hidden += i
            val who = byTarget.getOrPut(target) { LinkedHashMap() }
            val reactor = entries[i].reactor
            if (reaction.removed) {
                if (who[reactor] == reaction.emoji) {
                    who.remove(reactor)
                } else {
                    who.entries.firstOrNull { it.value == reaction.emoji }?.let { who.remove(it.key) }
                }
            } else {
                who.remove(reactor)
                who[reactor] = reaction.emoji
            }
        }
        val chips = HashMap<Int, List<Chip>>()
        for ((target, who) in byTarget) {
            val counts = LinkedHashMap<String, Int>()
            who.values.forEach { counts.merge(it, 1, Int::plus) }
            if (counts.isNotEmpty()) chips[target] = counts.map { Chip(it.key, it.value) }
        }
        return Resolved(chips, hidden)
    }

    // endregion
}
