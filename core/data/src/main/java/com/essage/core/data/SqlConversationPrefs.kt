package com.essage.core.data

import android.content.ContentValues
import android.util.Log
import com.essage.core.telephony.Conversation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [ConversationPrefs] kept in memory and written through to [DataDatabase]. The table is tiny
 * (one row per conversation the user touched); a change deletes and inserts only the rows that
 * differ, in one transaction.
 */
internal class SqlConversationPrefs(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Whether an archived thread's messages since it was archived include one the user would see;
     * false when all of them are hidden spam, which then leaves the thread archived. Null when
     * that can't be told (the thread comes back, as with any new message).
     */
    private val wakes: suspend (Waking) -> Boolean? = { true },
) : ConversationPrefs {

    private val state = MutableStateFlow<List<PrefEntry>>(emptyList())
    private val writeLock = Mutex()

    /** Row ids of each stored entry (equal entries have several); what the table holds right now. */
    private val rowIds = HashMap<PrefEntry, ArrayList<Long>>()

    @Volatile private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            state.value = readAll()
            loaded = true
        }
    }

    private fun entries(): Flow<List<PrefEntry>> = flow {
        ensureLoaded()
        emitAll(state)
    }.flowOn(Dispatchers.IO)

    override fun flags(): Flow<Map<Long, ConversationFlags>> = entries()
        .map { list -> list.filter { it.threadId >= 0 }.associate { it.threadId to it.toFlags() } }
        .distinctUntilChanged()

    override fun pinnedThreadIds(): Flow<Set<Long>> = flags()
        .map { map -> map.values.filter { it.isPinned }.mapTo(HashSet()) { it.threadId } }
        .distinctUntilChanged()

    override fun archivedThreadIds(): Flow<Set<Long>> = flags()
        .map { map -> map.values.filter { it.isArchived }.mapTo(HashSet()) { it.threadId } }
        .distinctUntilChanged()

    override fun organize(conversations: Flow<List<Conversation>>): Flow<OrganizedConversations> =
        combine(conversations.onEach { reconcileQuietly(it) }, entries()) { list, entries ->
            ConversationPrefsLogic.organize(list, entries, clock())
        }.distinctUntilChanged()

    /** Housekeeping only: a failed write (disk full) must not end the inbox's flow. */
    private suspend fun reconcileQuietly(conversations: List<Conversation>) {
        try {
            reconcile(conversations)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not reconcile conversation prefs", e)
        }
    }

    override suspend fun pin(threadId: Long, addresses: List<String>) = modify {
        ConversationPrefsLogic.pin(it, threadId, ParticipantKey.of(addresses), clock())
    }

    override suspend fun unpin(threadId: Long) = modify { ConversationPrefsLogic.unpin(it, threadId) }

    override suspend fun archive(threadId: Long, addresses: List<String>) = modify {
        ConversationPrefsLogic.archive(it, threadId, ParticipantKey.of(addresses), clock())
    }

    override suspend fun unarchive(threadId: Long) = modify { ConversationPrefsLogic.unarchive(it, threadId) }

    override suspend fun mute(threadId: Long, addresses: List<String>, untilMillis: Long) = modify {
        ConversationPrefsLogic.mute(it, threadId, ParticipantKey.of(addresses), untilMillis)
    }

    override suspend fun unmute(threadId: Long) = modify { ConversationPrefsLogic.unmute(it, threadId) }

    override suspend fun rename(threadId: Long, addresses: List<String>, name: String?) = modify {
        ConversationPrefsLogic.rename(it, threadId, ParticipantKey.of(addresses), name)
    }

    override fun nameOf(threadId: Long): String? {
        ensureLoaded()
        return state.value.firstOrNull { it.threadId == threadId }?.name
    }

    override suspend fun forget(threadId: Long) = modify { ConversationPrefsLogic.forget(it, threadId) }

    override fun isMuted(threadId: Long, address: String?, nowMillis: Long, recipients: Collection<String>?): Boolean {
        ensureLoaded()
        return ConversationPrefsLogic.isMuted(state.value, threadId, address, nowMillis, recipients)
    }

    override suspend fun reconcile(conversations: List<Conversation>) {
        if (conversations.isEmpty()) return
        val threads = conversations.map { it.toThreadInfo() }
        ensureLoadedOnIo()
        // Rare (an archived thread got a new message), and judged outside the write lock: it reads the thread.
        val quiet = ConversationPrefsLogic.waking(state.value, threads, clock())
            .filter { waking ->
                try {
                    wakes(waking) == false
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Could not tell whether an archived thread's new texts are hidden", e)
                    false
                }
            }
            .associate { it.threadId to it.dateMillis }
        modify { ConversationPrefsLogic.reconcile(it, threads, clock(), quiet = quiet) }
    }

    private suspend fun ensureLoadedOnIo() = withContext(Dispatchers.IO) { ensureLoaded() }

    /** Snapshot for backups. */
    internal suspend fun snapshot(): List<PrefEntry> = withContext(Dispatchers.IO) {
        ensureLoaded()
        state.value
    }

    /**
     * Folds entries from a backup into the stored ones (see [ConversationPrefsLogic.restore]).
     * New ones are matched to threads by participant key on the next [reconcile]; until then they
     * are orphans (kept for the grace period). Returns how many entries were added or changed.
     */
    internal suspend fun restore(restored: List<PrefEntry>): Int {
        var changed = 0
        modify { current ->
            val outcome = ConversationPrefsLogic.restore(current, restored, clock())
            changed = outcome.changed
            outcome.entries
        }
        return changed
    }

    private suspend fun modify(change: (List<PrefEntry>) -> List<PrefEntry>) {
        writeLock.withLock {
            withContext(Dispatchers.IO) {
                ensureLoaded()
                val before = state.value
                val after = change(before)
                if (after != before) {
                    writeAll(after)
                    state.value = after
                }
            }
        }
    }

    private fun readAll(): List<PrefEntry> = db.readableDatabase.query(
        DataDatabase.Prefs.TABLE, null, null, null, null, null, DataDatabase.Prefs.ID,
    ).use { c ->
        rowIds.clear()
        buildList {
            while (c.moveToNext()) {
                val entry = PrefEntry(
                    threadId = c.longOf(DataDatabase.Prefs.THREAD_ID),
                    participantKey = c.stringOrNull(DataDatabase.Prefs.KEY).orEmpty(),
                    pinnedAtMillis = c.longOrNull(DataDatabase.Prefs.PINNED_AT),
                    archivedAtMillis = c.longOrNull(DataDatabase.Prefs.ARCHIVED_AT),
                    mutedUntilMillis = c.longOrNull(DataDatabase.Prefs.MUTED_UNTIL),
                    orphanedAtMillis = c.longOrNull(DataDatabase.Prefs.ORPHANED_AT),
                    name = c.stringOrNull(DataDatabase.Prefs.NAME),
                )
                rowIds.getOrPut(entry) { ArrayList(1) } += c.longOf(DataDatabase.Prefs.ID)
                add(entry)
            }
        }
    }

    /** Brings the table to [entries]: rows that no longer match are deleted, new ones inserted, the rest untouched. */
    private fun writeAll(entries: List<PrefEntry>) {
        val wanted = entries.groupingBy { it }.eachCount()
        val deletes = ArrayList<Pair<PrefEntry, Long>>()
        for ((entry, ids) in rowIds) {
            val surplus = ids.size - (wanted[entry] ?: 0)
            if (surplus > 0) ids.takeLast(surplus).forEach { deletes += entry to it }
        }
        val inserts = ArrayList<Pair<PrefEntry, Long>>()
        db.writableDatabase.transaction {
            for ((_, id) in deletes) delete(DataDatabase.Prefs.TABLE, "${DataDatabase.Prefs.ID} = ?", arrayOf(id.toString()))
            for ((entry, count) in wanted) {
                repeat(count - (rowIds[entry]?.size ?: 0)) {
                    val values = ContentValues().apply {
                        put(DataDatabase.Prefs.THREAD_ID, entry.threadId)
                        put(DataDatabase.Prefs.KEY, entry.participantKey)
                        putOrNull(DataDatabase.Prefs.PINNED_AT, entry.pinnedAtMillis)
                        putOrNull(DataDatabase.Prefs.ARCHIVED_AT, entry.archivedAtMillis)
                        putOrNull(DataDatabase.Prefs.MUTED_UNTIL, entry.mutedUntilMillis)
                        putOrNull(DataDatabase.Prefs.ORPHANED_AT, entry.orphanedAtMillis)
                        if (entry.name == null) putNull(DataDatabase.Prefs.NAME) else put(DataDatabase.Prefs.NAME, entry.name)
                    }
                    inserts += entry to insertOrThrow(DataDatabase.Prefs.TABLE, null, values)
                }
            }
        }
        // Only now that the transaction committed does the bookkeeping follow.
        for ((entry, id) in deletes) rowIds[entry]?.remove(id)
        rowIds.values.removeAll { it.isEmpty() }
        for ((entry, id) in inserts) rowIds.getOrPut(entry) { ArrayList(1) } += id
    }
}
