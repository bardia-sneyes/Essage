package com.essage.core.data

import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamDefaults
import com.essage.core.intelligence.SpamFilter
import kotlinx.coroutines.flow.Flow

/** One entry of the spam words list. [isDefault] when it came from the curated defaults. */
data class SpamWord(val phrase: String, val isDefault: Boolean)

/** The three spam lists at one moment. Newest entries first. */
data class SpamListsState(
    val words: List<SpamWord> = emptyList(),
    val senders: List<SenderPattern> = emptyList(),
    val allowed: List<SenderPattern> = emptyList(),
) {
    /** The lists compiled for matching; built once per state. */
    val filter: SpamFilter by lazy { SpamFilter(words.map { it.phrase }, senders, allowed) }

    /** Default words the user removed ("Restore defaults" brings them back). */
    val removedDefaults: List<String>
        get() {
            val present = words.mapTo(HashSet()) { SpamFilter.normalizeWord(it.phrase) }
            return SpamDefaults.WORDS.filter { SpamFilter.normalizeWord(it) !in present }
        }
}

/**
 * The user's on-device spam lists: words and phrases, spam senders (exact or prefix) and the
 * "not spam" allow list. Matching lives in core:intelligence ([SpamFilter]); this stores the
 * lists, seeds the words with [SpamDefaults] on first run and includes them in backups.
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

    /** Puts back every default word that was removed; user words stay. Returns how many came back. */
    suspend fun restoreDefaultWords(): Int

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
}
