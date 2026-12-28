package com.essage.app.conversation

import com.essage.app.util.Addresses
import com.essage.app.util.TimeFormat
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ReactionParser
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import java.time.ZoneId

/** One row of the conversation list: a day separator or a message. */
sealed interface ConversationEntry {
    val key: String

    data class Day(val millis: Long, val epochDay: Long) : ConversationEntry {
        override val key: String get() = "day-$epochDay"
    }

    data class Bubble(
        val message: Message,
        /** A one-time code inside an incoming message, at or above the popup threshold. */
        val code: OtpMatch?,
        /** Time and status are shown once per run of messages from the same side. */
        val showMeta: Boolean,
        /** In a group, the sender's name above the first incoming bubble of each run. */
        val sender: String? = null,
        /** Key facts found in an incoming message (links, numbers, dates...), for links in the text. */
        val extractions: List<Extraction> = emptyList(),
        /** What the chips under an incoming message do. */
        val chips: List<ChipAction> = emptyList(),
        /** First / last message of a run from the same side: bubbles round off at the run's ends. */
        val startsRun: Boolean = true,
        val endsRun: Boolean = true,
        /** Reactions other people (or you) left on this message, folded in from tapback texts. */
        val reactions: List<ReactionParser.Chip> = emptyList(),
        /** A reply to an earlier message: what it quotes, shown above [text]. */
        val quote: Quote? = null,
        /** What the bubble shows: the body, less its quote line. */
        val text: String = message.body,
    ) : ConversationEntry {
        override val key: String get() = ConversationEntries.keyOf(message)
    }
}

/** The message a reply answers: its quoted words, who wrote it, and its key when it is still here. */
data class Quote(val text: String, val author: String?, val targetKey: String?)

/**
 * What the one-time code detector found per message, kept between [ConversationEntries.build]
 * calls: a new message re-builds the whole thread, and the other messages' bodies have not changed.
 * Bounded (least recently used goes first). Results are only valid for one detector setup, so
 * hand every build the same [scope] while it holds (for example the sender rules) and a new one
 * when it changes: a different scope empties the cache.
 */
class DetectCache(private val maxSize: Int = DEFAULT_SIZE) {
    private data class Key(val message: String, val body: String, val address: String?)

    /** A remembered result; the code itself can be none. */
    private class Found(val match: OtpMatch?)

    private val entries = object : LinkedHashMap<Key, Found>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Found>?) = size > maxSize
    }
    private var scope: Any? = null

    /** The detector's result for this message, from memory or from [detect]. */
    @Synchronized
    fun get(scope: Any?, messageKey: String, body: String, address: String?, detect: () -> OtpMatch?): OtpMatch? {
        if (scope !== this.scope) {
            entries.clear()
            this.scope = scope
        }
        val key = Key(messageKey, body, address)
        entries[key]?.let { return it.match }
        return detect().also { entries[key] = Found(it) }
    }

    @get:Synchronized
    val size: Int get() = entries.size

    companion object {
        /** A long thread plus some headroom; enough that scrolling one thread never evicts itself. */
        const val DEFAULT_SIZE = 3000
    }
}

object ConversationEntries {
    /** How far back a quote looks for the message it came from. */
    private const val QUOTE_LOOKBACK = 300

    /** Stable list key of a message; SMS and MMS ids overlap, so the kind is part of it. */
    fun keyOf(message: Message): String = (if (message.isMms) "mms-" else "sms-") + message.id

    /** Messages within this gap and from the same side share one time/status line. */
    const val GROUP_GAP_MS = 5 * 60 * 1000L

    /**
     * Turns oldest-first [messages] into oldest-first entries with a [ConversationEntry.Day]
     * before each new calendar day. The screen reverses them for its bottom-anchored list.
     *
     * [senderLabel] is set for group threads: runs then also break when the sender changes,
     * and each incoming run is labelled with its sender.
     */
    fun build(
        messages: List<Message>,
        detect: (String, String?) -> OtpMatch?,
        threshold: Float,
        zone: ZoneId = ZoneId.systemDefault(),
        senderLabel: ((String) -> String)? = null,
        /** Finds key facts in an incoming message; null skips extraction. */
        extract: ((Message) -> List<Extraction>)? = null,
        /** Turns those facts into chip actions. */
        chips: ((Message, List<Extraction>) -> List<ChipAction>)? = null,
        /** Names the user as the author of a quoted message, in the app language. */
        you: String = "You",
        /** Remembers [detect] results between builds; null runs it for every message every time. */
        detectCache: DetectCache? = null,
        /** What [detect] depends on besides the text (the sender rules): see [DetectCache]. */
        detectScope: Any? = null,
    ): List<ConversationEntry> {
        // Tapback texts that found their target fold into it and leave the list.
        val resolved = ReactionParser.resolve(
            messages.map { ReactionParser.Entry(it.body, if (it.direction == Direction.Outgoing) "me" else it.address) },
        )
        val shown = if (resolved.hidden.isEmpty()) messages else messages.filterIndexed { i, _ -> i !in resolved.hidden }
        val byMessage = java.util.IdentityHashMap<Message, List<ReactionParser.Chip>>()
        resolved.chips.forEach { (index, list) -> byMessage[messages[index]] = list }
        val reactionsOf = { message: Message -> byMessage[message].orEmpty() }
        // Bodies as quotes compare them, worked out when a reply first needs them.
        val comparable = arrayOfNulls<String>(shown.size)
        val out = ArrayList<ConversationEntry>(shown.size + 8)
        var lastDay = Long.MIN_VALUE
        shown.forEachIndexed { index, rawMessage ->
            val parsed = Quotes.parse(rawMessage.body)
            // The quote line is folded away: codes and links are looked for in the reply alone.
            val message = if (parsed == null) rawMessage else rawMessage.copy(body = parsed.reply)
            val quote = parsed?.let { p ->
                val wanted = Quotes.wanted(p.quote)
                val target = if (wanted == null) {
                    null
                } else {
                    (index - 1 downTo maxOf(0, index - QUOTE_LOOKBACK)).firstOrNull { j ->
                        (comparable[j] ?: Quotes.comparable(shown[j].body).also { comparable[j] = it }).startsWith(wanted)
                    }?.let { shown[it] }
                }
                Quote(
                    text = p.quote,
                    author = target?.let { t ->
                        when {
                            t.direction == Direction.Outgoing -> you
                            senderLabel != null -> senderLabel(t.address)
                            else -> null
                        }
                    },
                    targetKey = target?.let(::keyOf),
                )
            }
            val day = TimeFormat.epochDay(message.dateMillis, zone)
            if (day != lastDay) {
                out += ConversationEntry.Day(message.dateMillis, day)
                lastDay = day
            }
            val next = shown.getOrNull(index + 1)
            val group = senderLabel != null
            val endsRun = next == null ||
                next.direction != message.direction ||
                next.dateMillis - message.dateMillis > GROUP_GAP_MS ||
                TimeFormat.epochDay(next.dateMillis, zone) != day ||
                (group && !sameSender(next, message))
            val previous = shown.getOrNull(index - 1)
            // The same test as endsRun: in a 1:1 thread the address does not split runs.
            val startsRun = previous == null ||
                previous.direction != message.direction ||
                message.dateMillis - previous.dateMillis > GROUP_GAP_MS ||
                TimeFormat.epochDay(previous.dateMillis, zone) != day ||
                (group && !sameSender(previous, message))
            val sender = if (senderLabel != null && message.direction == Direction.Incoming && startsRun) {
                senderLabel(message.address)
            } else {
                null
            }
            val code = if (message.direction == Direction.Incoming) {
                val detected = if (detectCache == null) {
                    detect(message.body, message.address)
                } else {
                    detectCache.get(detectScope, keyOf(rawMessage), message.body, message.address) {
                        detect(message.body, message.address)
                    }
                }
                detected?.takeIf { it.confidence >= threshold }
            } else {
                null
            }
            val showMeta = endsRun || message.status == MessageStatus.Failed || message.status.isOnItsWay
            val found = if (extract != null && message.direction == Direction.Incoming && message.body.isNotBlank()) {
                extract(message)
            } else {
                emptyList()
            }
            val actions = if (chips != null && message.direction == Direction.Incoming) chips(message, found) else emptyList()
            out += ConversationEntry.Bubble(
                message = rawMessage,
                code = code,
                showMeta = showMeta,
                sender = sender,
                extractions = found,
                chips = actions,
                startsRun = startsRun,
                endsRun = endsRun,
                reactions = reactionsOf(rawMessage),
                quote = quote,
                text = message.body,
            )
        }
        return out
    }

    private fun sameSender(a: Message, b: Message): Boolean =
        a.direction == b.direction && (a.direction == Direction.Outgoing || Addresses.same(a.address, b.address))
}
