package com.essage.core.data

import com.essage.core.telephony.Conversation

/** One stored row: [ConversationFlags] plus bookkeeping. */
internal data class PrefEntry(
    /** -1 when unknown (restored from a backup, not matched yet). */
    val threadId: Long,
    val participantKey: String,
    val pinnedAtMillis: Long? = null,
    val archivedAtMillis: Long? = null,
    val mutedUntilMillis: Long? = null,
    /** Since when no thread matches this entry; null while matched. */
    val orphanedAtMillis: Long? = null,
    /** The name the user gave the conversation (groups); null keeps the members' names. */
    val name: String? = null,
) {
    val isEmpty: Boolean get() = pinnedAtMillis == null && archivedAtMillis == null && mutedUntilMillis == null && name == null

    fun toFlags() = ConversationFlags(threadId, participantKey, pinnedAtMillis, archivedAtMillis, mutedUntilMillis, name)
}

/** What [ConversationPrefsLogic.reconcile] needs to know about a live thread. */
internal data class ThreadInfo(val threadId: Long, val participantKey: String, val dateMillis: Long)

internal fun Conversation.toThreadInfo() =
    ThreadInfo(threadId, ParticipantKey.of(recipients.map { it.address }), dateMillis)

/** An archived conversation with messages newer than its archiving, which would bring it back. */
internal data class Waking(val threadId: Long, val archivedAtMillis: Long, val dateMillis: Long)

/** What [ConversationPrefsLogic.restore] made of the stored entries and a backup's. */
internal class RestoreOutcome(val entries: List<PrefEntry>, val changed: Int)

/** Pure state transitions behind [ConversationPrefs]; JVM-testable. */
internal object ConversationPrefsLogic {

    /** How long an entry whose conversation disappeared is kept, in case it comes back. */
    const val ORPHAN_GRACE_MILLIS: Long = 7L * 24 * 60 * 60 * 1000

    /**
     * Applies [change] to the entry of [threadId] (or, failing that, of [participantKey]),
     * creating it when missing, and drops it if nothing is left set.
     */
    fun update(
        entries: List<PrefEntry>,
        threadId: Long,
        participantKey: String?,
        change: (PrefEntry) -> PrefEntry,
    ): List<PrefEntry> {
        var index = entries.indexOfFirst { it.threadId == threadId }
        if (index < 0 && !participantKey.isNullOrEmpty()) {
            index = entries.indexOfFirst { it.participantKey == participantKey }
        }
        val base = if (index >= 0) entries[index] else PrefEntry(threadId, participantKey.orEmpty())
        val changed = change(base).let { e ->
            e.copy(
                threadId = threadId,
                participantKey = participantKey?.takeIf { it.isNotEmpty() } ?: e.participantKey,
                orphanedAtMillis = null,
            )
        }
        val result = entries.toMutableList()
        if (index >= 0) result.removeAt(index)
        if (!changed.isEmpty) result.add(changed)
        return result
    }

    fun pin(entries: List<PrefEntry>, threadId: Long, key: String, now: Long) =
        update(entries, threadId, key) { it.copy(pinnedAtMillis = it.pinnedAtMillis ?: now, archivedAtMillis = null) }

    fun unpin(entries: List<PrefEntry>, threadId: Long) =
        update(entries, threadId, null) { it.copy(pinnedAtMillis = null) }

    fun archive(entries: List<PrefEntry>, threadId: Long, key: String, now: Long) =
        update(entries, threadId, key) { it.copy(archivedAtMillis = now, pinnedAtMillis = null) }

    fun unarchive(entries: List<PrefEntry>, threadId: Long) =
        update(entries, threadId, null) { it.copy(archivedAtMillis = null) }

    fun mute(entries: List<PrefEntry>, threadId: Long, key: String, until: Long) =
        update(entries, threadId, key) { it.copy(mutedUntilMillis = until) }

    fun unmute(entries: List<PrefEntry>, threadId: Long) =
        update(entries, threadId, null) { it.copy(mutedUntilMillis = null) }

    /** A blank [name] clears it. */
    fun rename(entries: List<PrefEntry>, threadId: Long, key: String, name: String?) =
        update(entries, threadId, key) { it.copy(name = name?.trim()?.takeIf { n -> n.isNotEmpty() }) }

    fun forget(entries: List<PrefEntry>, threadId: Long) = entries.filterNot { it.threadId == threadId }

    /** Live threads by id and by participant key, to match stored entries against. */
    private class Matcher(threads: List<ThreadInfo>) {
        val byId = threads.associateBy { it.threadId }

        // Several threads can share a key (e.g. "+1555..." and "555..."); prefer the newest.
        private val byKey = threads.filter { it.participantKey.isNotEmpty() }
            .groupBy { it.participantKey }
            .mapValues { (_, list) -> list.maxBy { it.dateMillis } }

        fun match(entry: PrefEntry): ThreadInfo? {
            val sameId = byId[entry.threadId]
            return when {
                sameId != null && (entry.participantKey.isEmpty() || sameId.participantKey == entry.participantKey) -> sameId
                entry.participantKey.isNotEmpty() -> byKey[entry.participantKey]
                else -> null
            }
        }
    }

    /** Archived, unmuted conversations that [reconcile] would bring back for a newer message. */
    fun waking(entries: List<PrefEntry>, threads: List<ThreadInfo>, now: Long): List<Waking> {
        val matcher = Matcher(threads)
        return entries.mapNotNull { entry ->
            val archivedAt = entry.archivedAtMillis ?: return@mapNotNull null
            val match = matcher.match(entry) ?: return@mapNotNull null
            if (match.dateMillis > archivedAt && !entry.isMutedAt(now)) Waking(match.threadId, archivedAt, match.dateMillis) else null
        }
    }

    /**
     * See [ConversationPrefs.reconcile]. [quiet] holds the threads (by id) whose messages since
     * they were archived are all hidden spam, each with its latest message time: those stay
     * archived, and count as archived as of that message, so the same texts aren't judged again.
     */
    fun reconcile(
        entries: List<PrefEntry>,
        threads: List<ThreadInfo>,
        now: Long,
        orphanGraceMillis: Long = ORPHAN_GRACE_MILLIS,
        quiet: Map<Long, Long> = emptyMap(),
    ): List<PrefEntry> {
        val matcher = Matcher(threads)
        val merged = LinkedHashMap<Long, PrefEntry>()
        val orphans = ArrayList<PrefEntry>()
        for (entry in entries) {
            val sameId = matcher.byId[entry.threadId]
            val match = matcher.match(entry)
            if (match == null) {
                val since = entry.orphanedAtMillis ?: now
                if (now - since <= orphanGraceMillis) {
                    orphans += entry.copy(threadId = if (sameId != null) -1 else entry.threadId, orphanedAtMillis = since)
                }
                continue
            }
            var live = entry.copy(threadId = match.threadId, participantKey = match.participantKey, orphanedAtMillis = null)
            val archivedAt = live.archivedAtMillis
            if (archivedAt != null && match.dateMillis > archivedAt && !live.isMutedAt(now)) {
                live = if (quiet[match.threadId]?.let { it >= match.dateMillis } == true) {
                    // Only hidden spam since: it stays archived.
                    live.copy(archivedAtMillis = match.dateMillis)
                } else {
                    // A newer message: back to the inbox, like other messaging apps do.
                    live.copy(archivedAtMillis = null)
                }
            }
            merged[match.threadId] = merged[match.threadId]?.let { mergeEntries(it, live) } ?: live
        }
        return (merged.values + orphans).map { clearExpiredMute(it, now) }.filterNot { it.isEmpty }
    }

    /** Pinned / inbox / archived split; [conversations] keep their order (newest first). */
    fun organize(conversations: List<Conversation>, entries: List<PrefEntry>, now: Long): OrganizedConversations {
        val byId = entries.filter { it.threadId >= 0 }.associateBy { it.threadId }
        val pinned = ArrayList<ConversationItem>()
        val inbox = ArrayList<ConversationItem>()
        val archived = ArrayList<ConversationItem>()
        for (conversation in conversations) {
            val flags = byId[conversation.threadId]?.toFlags()
            val named = flags?.name?.let { conversation.copy(customTitle = it) } ?: conversation
            val item = ConversationItem(named, flags, flags?.isMuted(now) == true)
            when {
                flags?.isPinned == true -> pinned += item
                flags?.isArchived == true -> archived += item
                else -> inbox += item
            }
        }
        pinned.sortBy { it.flags?.pinnedAtMillis }
        return OrganizedConversations(pinned, inbox, archived)
    }

    /**
     * Mute check for notifications: by thread id, or else by the participant key of the thread's
     * [recipients] (for a just re-created thread). Without [recipients] the thread is taken to be
     * one-to-one with [address]. A group is matched only by its own key, so muting one person
     * never silences the groups they post in.
     */
    fun isMuted(
        entries: List<PrefEntry>,
        threadId: Long,
        address: String?,
        now: Long,
        recipients: Collection<String>? = null,
    ): Boolean {
        entries.firstOrNull { it.threadId == threadId }?.let { return it.isMutedAt(now) }
        val key = when {
            !recipients.isNullOrEmpty() -> ParticipantKey.of(recipients)
            address != null -> ParticipantKey.of(listOf(address))
            else -> ""
        }
        if (key.isEmpty()) return false
        return entries.any { it.participantKey == key && it.isMutedAt(now) }
    }

    /**
     * Folds the entries of a backup into [current]: an unknown participant key is added (as an
     * orphan until [reconcile] finds its thread), a known one is merged with [mergeEntries] so
     * neither side's pin, archive, mute or name is lost. Mutes that already ended are not restored.
     * [RestoreOutcome.changed] counts the entries that were added or actually changed.
     */
    fun restore(current: List<PrefEntry>, restored: List<PrefEntry>, now: Long): RestoreOutcome {
        val result = current.toMutableList()
        var changed = 0
        for (raw in restored) {
            val entry = raw.copy(mutedUntilMillis = raw.mutedUntilMillis?.takeIf { it > now })
            if (entry.participantKey.isEmpty() || entry.isEmpty) continue
            val index = result.indexOfFirst { it.participantKey == entry.participantKey }
            if (index < 0) {
                result += entry.copy(threadId = -1, orphanedAtMillis = now)
                changed++
            } else {
                val merged = mergeEntries(result[index], entry)
                if (merged != result[index]) {
                    result[index] = merged
                    changed++
                }
            }
        }
        return RestoreOutcome(result, changed)
    }

    /** Two entries landed on one thread (e.g. a restored one and a local one): keep the union. */
    fun mergeEntries(a: PrefEntry, b: PrefEntry): PrefEntry = a.copy(
        pinnedAtMillis = listOfNotNull(a.pinnedAtMillis, b.pinnedAtMillis).minOrNull(),
        archivedAtMillis = listOfNotNull(a.archivedAtMillis, b.archivedAtMillis).maxOrNull(),
        mutedUntilMillis = listOfNotNull(a.mutedUntilMillis, b.mutedUntilMillis).maxOrNull(),
        name = a.name ?: b.name,
    ).let { if (it.pinnedAtMillis != null) it.copy(archivedAtMillis = null) else it }

    private fun clearExpiredMute(entry: PrefEntry, now: Long): PrefEntry {
        val until = entry.mutedUntilMillis ?: return entry
        return if (until <= now) entry.copy(mutedUntilMillis = null) else entry
    }

    private fun PrefEntry.isMutedAt(now: Long) = mutedUntilMillis != null && mutedUntilMillis > now
}
