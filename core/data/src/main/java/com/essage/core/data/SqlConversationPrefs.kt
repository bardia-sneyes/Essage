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
 * (one row per conversation the user touched), so every change rewrites it in one transaction.
 */
internal class SqlConversationPrefs(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : ConversationPrefs {

    private val state = MutableStateFlow<List<PrefEntry>>(emptyList())
    private val writeLock = Mutex()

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
        modify { ConversationPrefsLogic.reconcile(it, threads, clock()) }
    }

    /** Snapshot for backups. */
    internal suspend fun snapshot(): List<PrefEntry> = withContext(Dispatchers.IO) {
        ensureLoaded()
        state.value
    }

    /**
     * Adds entries from a backup. They are matched to threads by participant key on the next
     * [reconcile]; until then they are orphans (kept for the grace period).
     */
    internal suspend fun restore(restored: List<PrefEntry>) = modify { current ->
        val now = clock()
        current + restored
            .filter { it.participantKey.isNotEmpty() && !it.isEmpty }
            .filter { r -> current.none { it.participantKey == r.participantKey } }
            .map { it.copy(threadId = -1, orphanedAtMillis = now) }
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
        buildList {
            while (c.moveToNext()) {
                add(
                    PrefEntry(
                        threadId = c.longOf(DataDatabase.Prefs.THREAD_ID),
                        participantKey = c.stringOrNull(DataDatabase.Prefs.KEY).orEmpty(),
                        pinnedAtMillis = c.longOrNull(DataDatabase.Prefs.PINNED_AT),
                        archivedAtMillis = c.longOrNull(DataDatabase.Prefs.ARCHIVED_AT),
                        mutedUntilMillis = c.longOrNull(DataDatabase.Prefs.MUTED_UNTIL),
                        orphanedAtMillis = c.longOrNull(DataDatabase.Prefs.ORPHANED_AT),
                        name = c.stringOrNull(DataDatabase.Prefs.NAME),
                    ),
                )
            }
        }
    }

    private fun writeAll(entries: List<PrefEntry>) {
        db.writableDatabase.transaction {
            delete(DataDatabase.Prefs.TABLE, null, null)
            for (e in entries) {
                val values = ContentValues().apply {
                    put(DataDatabase.Prefs.THREAD_ID, e.threadId)
                    put(DataDatabase.Prefs.KEY, e.participantKey)
                    putOrNull(DataDatabase.Prefs.PINNED_AT, e.pinnedAtMillis)
                    putOrNull(DataDatabase.Prefs.ARCHIVED_AT, e.archivedAtMillis)
                    putOrNull(DataDatabase.Prefs.MUTED_UNTIL, e.mutedUntilMillis)
                    putOrNull(DataDatabase.Prefs.ORPHANED_AT, e.orphanedAtMillis)
                    if (e.name == null) putNull(DataDatabase.Prefs.NAME) else put(DataDatabase.Prefs.NAME, e.name)
                }
                insertOrThrow(DataDatabase.Prefs.TABLE, null, values)
            }
        }
    }
}
