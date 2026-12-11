package com.essage.core.data

import com.essage.core.intelligence.PersonalLayer
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.SpamOptions
import kotlinx.coroutines.flow.Flow

/** One entry of the spam words list, as the user typed it (trimmed and single-spaced). */
data class SpamWord(val phrase: String)

/** A text the user judged, to teach the ad filter ([SpamLists.learn]). */
data class FeedbackText(val body: String, val sender: String?)

/** What one [SpamLists.judge] changed, to hand to [SpamLists.undo]. */
interface SpamMark

/** The three spam lists at one moment, newest entries first, and how they are applied. */
data class SpamListsState(
    val words: List<SpamWord> = emptyList(),
    val senders: List<SenderPattern> = emptyList(),
    val allowed: List<SenderPattern> = emptyList(),
    val options: SpamOptions = SpamOptions(),
    /** What the ad filter learned from the user's "Spam" and "Not spam" ([SpamLists.learn]). */
    val personal: PersonalLayer = PersonalLayer.EMPTY,
) {
    /** How many judged texts [personal] was learned from. */
    val learned: Int get() = personal.examples

    /** The lists compiled for matching; built once per state. */
    val filter: SpamFilter by lazy { SpamFilter(words.map { it.phrase }, senders, allowed, options, personal) }
}

/**
 * The user's on-device spam lists: words and phrases, spam senders (exact or prefix) and the
 * "not spam" allow list. Matching lives in core:intelligence ([SpamFilter]); this stores the
 * lists (the words start empty: only the user's own) and includes them in backups. The
 * [SpamOptions] come from the app's settings through [setOptions].
 *
 * Spam is not blocking: a listed sender's texts are still stored, they only go quietly to the
 * Spam section. See [Blocking] for senders whose texts are dropped.
 */
interface SpamLists {

    /** The lists, re-emitted on every change. */
    fun changes(): Flow<SpamListsState>

    /** Current lists. Reads the database on first use; call off the main thread. */
    fun current(): SpamListsState

    /** [current] compiled, for receivers and categorizers. Cached until the next change. */
    fun filter(): SpamFilter = current().filter

    /** Adds a word or phrase; true when it is listed afterwards, false for blank input. */
    suspend fun addWord(phrase: String): Boolean

    suspend fun removeWord(phrase: String)

    /** How the lists are applied from now on; [changes] re-emits when they differ. Cheap, no I/O. */
    fun setOptions(options: SpamOptions)

    /**
     * Adds a spam sender; true when it is listed afterwards. An exact entry also takes the
     * sender off the allow list.
     */
    suspend fun addSender(pattern: SenderPattern): Boolean

    suspend fun removeSender(pattern: SenderPattern)

    /** Adds a "not spam" sender; an exact entry also takes the sender off the spam numbers list. */
    suspend fun addAllowed(pattern: SenderPattern): Boolean

    suspend fun removeAllowed(pattern: SenderPattern)

    /** "Report spam": [address] goes on the spam numbers list and off the allow list. */
    suspend fun reportSpam(address: String): Boolean =
        SenderPattern.parse(address)?.copy(isPrefix = false)?.let { addSender(it) } ?: false

    /** "Not spam": [address] goes on the allow list and off the spam numbers list. */
    suspend fun markNotSpam(address: String): Boolean =
        SenderPattern.parse(address)?.copy(isPrefix = false)?.let { addAllowed(it) } ?: false

    /**
     * Teaches the ad filter that texts like [texts] should be hidden ([hide]) or kept. Texts it may
     * never hide anyway (codes, the user's own bills) are not learned from, and with [hide], neither
     * are texts that read like a service's codes, payments or deliveries: reporting a shop's thread
     * must not teach the phone to hide its receipts. The filter is retrained on everything learned
     * so far; the newest [MAX_FEEDBACK] texts are kept.
     */
    suspend fun learn(texts: List<FeedbackText>, hide: Boolean) {}

    /**
     * "Report spam" ([spam]) or "Not spam" in one step: [reportSpam] or [markNotSpam] for [address],
     * and [learn] from [texts]. Returns what it changed, for [undo].
     */
    suspend fun judge(address: String, spam: Boolean, texts: List<FeedbackText> = emptyList()): SpamMark

    /**
     * Takes back exactly what [mark] changed: entries it added go, entries it removed return with
     * their old place in the lists, and the texts it taught are unlearned. Changes made since stay.
     */
    suspend fun undo(mark: SpamMark)

    /** Forgets everything [learn] taught. */
    suspend fun forgetLearned() {}

    companion object {
        /** Judged texts kept for learning; older ones are dropped. */
        const val MAX_FEEDBACK = 1_000
    }
}
