package com.essage.core.data

import android.content.ContentValues
import com.essage.core.data.DataDatabase.Drafts as Table
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** [Drafts] kept in memory and written through to [DataDatabase] (a handful of rows at most). */
internal class SqlDrafts(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : Drafts {

    private val state = MutableStateFlow<List<Draft>?>(null)
    private val writeLock = Mutex()

    override fun changes(): Flow<List<Draft>> = flow {
        current()
        emitAll(state.filterNotNull())
    }.flowOn(Dispatchers.IO)

    override fun current(): List<Draft> {
        state.value?.let { return it }
        synchronized(this) {
            state.value?.let { return it }
            return read().also { state.value = it }
        }
    }

    override suspend fun save(threadId: Long, addresses: List<String>, text: String) =
        modify { DraftBook.save(it, threadId, addresses, text, clock()) }

    override suspend fun clear(threadId: Long, addresses: List<String>) =
        modify { DraftBook.clear(it, threadId, addresses) }

    private suspend fun modify(change: (List<Draft>) -> List<Draft>) {
        writeLock.withLock {
            withContext(Dispatchers.IO) {
                val before = current()
                val after = change(before)
                if (after != before) {
                    write(before, after)
                    state.value = after
                }
            }
        }
    }

    /** Applies only the rows that differ between [before] and [after], in one transaction. */
    private fun write(before: List<Draft>, after: List<Draft>) {
        val changes = DraftRowChanges.between(before, after)
        db.writableDatabase.transaction {
            for (d in changes.delete) {
                delete(
                    Table.TABLE,
                    "${Table.THREAD_ID} = ? AND ${Table.KEY} = ? AND ${Table.ADDRESSES} = ? AND ${Table.TEXT} = ? AND ${Table.UPDATED_AT} = ?",
                    arrayOf(
                        d.threadId.toString(), d.participantKey, DraftBook.joinAddresses(d.addresses),
                        d.text, d.updatedAtMillis.toString(),
                    ),
                )
            }
            for (d in changes.insert) {
                val values = ContentValues().apply {
                    put(Table.THREAD_ID, d.threadId)
                    put(Table.KEY, d.participantKey)
                    put(Table.ADDRESSES, DraftBook.joinAddresses(d.addresses))
                    put(Table.TEXT, d.text)
                    put(Table.UPDATED_AT, d.updatedAtMillis)
                }
                insertOrThrow(Table.TABLE, null, values)
            }
        }
    }

    private fun read(): List<Draft> = db.readableDatabase.query(
        Table.TABLE, null, null, null, null, null, "${Table.UPDATED_AT} DESC",
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    Draft(
                        threadId = c.longOf(Table.THREAD_ID),
                        participantKey = c.stringOrNull(Table.KEY).orEmpty(),
                        addresses = DraftBook.splitAddresses(c.stringOrNull(Table.ADDRESSES).orEmpty()),
                        text = c.stringOrNull(Table.TEXT).orEmpty(),
                        updatedAtMillis = c.longOf(Table.UPDATED_AT),
                    ),
                )
            }
        }
    }
}

/**
 * The row-level difference between two draft lists: rows to delete (matched on every column, which
 * removes all identical copies) and rows to insert. Drafts that did not change are not touched, so
 * typing in one conversation does not rewrite the others.
 */
internal class DraftRowChanges(val delete: List<Draft>, val insert: List<Draft>) {

    companion object {
        fun between(before: List<Draft>, after: List<Draft>): DraftRowChanges {
            val was = before.groupingBy { it }.eachCount()
            val now = after.groupingBy { it }.eachCount()
            val delete = ArrayList<Draft>()
            val insert = ArrayList<Draft>()
            for (draft in was.keys + now.keys) {
                val old = was[draft] ?: 0
                val new = now[draft] ?: 0
                if (old == new) continue
                // Rows are matched on content, so a changed count means: clear them all, add what is wanted.
                if (old > 0) delete += draft
                repeat(new) { insert += draft }
            }
            return DraftRowChanges(delete, insert)
        }
    }
}
