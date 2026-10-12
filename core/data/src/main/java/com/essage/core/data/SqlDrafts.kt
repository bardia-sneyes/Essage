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
                    write(after)
                    state.value = after
                }
            }
        }
    }

    private fun write(drafts: List<Draft>) {
        db.writableDatabase.transaction {
            delete(Table.TABLE, null, null)
            for (d in drafts) {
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
