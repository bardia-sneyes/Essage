package com.essage.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.essage.core.data.DataDatabase.Starred as Table
import com.essage.core.telephony.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** [StarredMessages] over the module database, with the list cached in memory. */
internal class SqlStarredMessages(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : StarredMessages {

    private val state = MutableStateFlow<List<StarredMessage>?>(null)

    override fun changes(): Flow<List<StarredMessage>> = flow {
        current()
        emitAll(state.filterNotNull())
    }.flowOn(Dispatchers.IO)

    private fun current(): List<StarredMessage> {
        state.value?.let { return it }
        synchronized(this) {
            state.value?.let { return it }
            return read().also { state.value = it }
        }
    }

    override suspend fun star(messages: List<Message>, title: String) = write {
        val now = clock()
        for (message in messages) {
            val e = StarredMessages.entryOf(message, title, now)
            val values = ContentValues().apply {
                put(Table.KEY, e.key)
                put(Table.MESSAGE_ID, e.messageId)
                put(Table.IS_MMS, if (e.isMms) 1 else 0)
                put(Table.THREAD_ID, e.threadId)
                put(Table.ADDRESS, e.address)
                put(Table.TITLE, e.title)
                put(Table.TEXT, e.text)
                put(Table.OUTGOING, if (e.outgoing) 1 else 0)
                put(Table.DATE, e.dateMillis)
                put(Table.STARRED_AT, e.starredAtMillis)
            }
            insertWithOnConflict(Table.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    override suspend fun unstar(keys: Collection<String>) {
        if (keys.isEmpty()) return
        write { keys.forEach { delete(Table.TABLE, "${Table.KEY} = ?", arrayOf(it)) } }
    }

    private suspend fun write(block: SQLiteDatabase.() -> Unit) = withContext(Dispatchers.IO) {
        synchronized(this@SqlStarredMessages) {
            db.writableDatabase.transaction(block)
            state.value = read()
        }
    }

    private fun read(): List<StarredMessage> = db.readableDatabase.query(
        Table.TABLE, null, null, null, null, null, "${Table.STARRED_AT} DESC, ${Table.DATE} DESC",
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    StarredMessage(
                        key = c.stringOrNull(Table.KEY).orEmpty(),
                        messageId = c.longOf(Table.MESSAGE_ID),
                        isMms = c.intOf(Table.IS_MMS) != 0,
                        threadId = c.longOf(Table.THREAD_ID),
                        address = c.stringOrNull(Table.ADDRESS).orEmpty(),
                        title = c.stringOrNull(Table.TITLE).orEmpty(),
                        text = c.stringOrNull(Table.TEXT).orEmpty(),
                        outgoing = c.intOf(Table.OUTGOING) != 0,
                        dateMillis = c.longOf(Table.DATE),
                        starredAtMillis = c.longOf(Table.STARRED_AT),
                    ),
                )
            }
        }
    }
}
