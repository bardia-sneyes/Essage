package com.essage.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.essage.core.data.DataDatabase.MoneyAccounts
import com.essage.core.data.DataDatabase.MoneyCategories
import com.essage.core.data.DataDatabase.MoneyMarks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyMark
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** [MoneyStore] over the module database; the (small) tables are kept in memory. */
internal class SqlMoney(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : MoneyStore {

    private val state = MutableStateFlow<MoneyData?>(null)

    override fun changes(): Flow<MoneyData> = flow {
        current()
        emitAll(state.filterNotNull())
    }.flowOn(Dispatchers.IO)

    override fun current(): MoneyData {
        state.value?.let { return it }
        synchronized(this) {
            state.value?.let { return it }
            return read().also { state.value = it }
        }
    }

    override suspend fun label(movements: Collection<String>, category: String?) = write {
        for (key in movements) change(key) { it.copy(category = category, updatedAtMillis = clock()) }
    }

    // Not a choice of the user's, so the time of the last one stays.
    override suspend fun remember(movement: String, payee: String?, card: String?) {
        if (payee == null && card == null) return
        write { change(movement) { it.copy(payee = payee ?: it.payee, card = card ?: it.card) } }
    }

    override suspend fun note(movement: String, note: String?) = write {
        change(movement) { it.copy(note = note?.trim()?.ifEmpty { null }) }
    }

    override suspend fun setBusiness(account: String, business: Boolean) = write { putAccount(account, business) }

    override suspend fun addCategory(name: String, incoming: Boolean): MoneyCategory? {
        val clean = name.trim().ifEmpty { return null }
        val side = if (incoming) MoneyCategory.Side.In else MoneyCategory.Side.Out
        current().custom.firstOrNull { it.side == side && it.name.equals(clean, ignoreCase = true) }?.let { return it }
        val category = MoneyCategory("c-" + UUID.randomUUID(), side, name = clean)
        write { putCategory(category) }
        return category
    }

    override suspend fun removeCategory(id: String) = write {
        delete(MoneyCategories.TABLE, "${MoneyCategories.ID} = ?", arrayOf(id))
        update(MoneyMarks.TABLE, ContentValues().apply { putNull(MoneyMarks.CATEGORY) }, "${MoneyMarks.CATEGORY} = ?", arrayOf(id))
    }

    /** Adds what a backup has and the phone doesn't; returns how much that was. */
    suspend fun restore(backup: MoneyData): Int {
        var added = 0
        write {
            val here = read()
            for (category in backup.custom) if (here.custom.none { it.id == category.id }) {
                putCategory(category)
                added++
            }
            for ((account, business) in backup.business) if (account !in here.business) {
                putAccount(account, business)
                added++
            }
            for ((key, mark) in backup.marks) if (key !in here.marks) {
                putMark(mark)
                added++
            }
        }
        return added
    }

    private suspend fun write(block: SQLiteDatabase.() -> Unit) = withContext(Dispatchers.IO) {
        synchronized(this@SqlMoney) {
            db.writableDatabase.transaction { block() }
            state.value = read()
        }
    }

    private fun SQLiteDatabase.change(key: String, edit: (MoneyMark) -> MoneyMark) {
        val old = query(MoneyMarks.TABLE, null, "${MoneyMarks.KEY} = ?", arrayOf(key), null, null, null).use { if (it.moveToNext()) it.mark() else null }
        val next = edit(old ?: MoneyMark(key))
        if (next.category == null && next.payee == null && next.card == null && next.note == null) {
            delete(MoneyMarks.TABLE, "${MoneyMarks.KEY} = ?", arrayOf(key))
        } else {
            putMark(next)
        }
    }

    private fun SQLiteDatabase.putMark(mark: MoneyMark) {
        val values = ContentValues().apply {
            put(MoneyMarks.KEY, mark.key)
            put(MoneyMarks.CATEGORY, mark.category)
            put(MoneyMarks.PAYEE, mark.payee)
            put(MoneyMarks.CARD, mark.card)
            put(MoneyMarks.NOTE, mark.note)
            put(MoneyMarks.UPDATED_AT, mark.updatedAtMillis)
        }
        insertWithOnConflict(MoneyMarks.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun SQLiteDatabase.putAccount(account: String, business: Boolean) {
        val values = ContentValues().apply {
            put(MoneyAccounts.KEY, account)
            put(MoneyAccounts.BUSINESS, if (business) 1 else 0)
        }
        insertWithOnConflict(MoneyAccounts.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun SQLiteDatabase.putCategory(category: MoneyCategory) {
        val values = ContentValues().apply {
            put(MoneyCategories.ID, category.id)
            put(MoneyCategories.NAME, category.name)
            put(MoneyCategories.INCOMING, if (category.side == MoneyCategory.Side.In) 1 else 0)
            put(MoneyCategories.CREATED_AT, clock())
        }
        insertWithOnConflict(MoneyCategories.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun read(): MoneyData {
        val database = db.readableDatabase
        val marks = HashMap<String, MoneyMark>()
        database.query(MoneyMarks.TABLE, null, null, null, null, null, null).use { c -> while (c.moveToNext()) c.mark().let { marks[it.key] = it } }
        val business = HashMap<String, Boolean>()
        database.query(MoneyAccounts.TABLE, null, null, null, null, null, null).use { c ->
            while (c.moveToNext()) business[c.getString(c.getColumnIndexOrThrow(MoneyAccounts.KEY))] = c.intOf(MoneyAccounts.BUSINESS) != 0
        }
        val custom = ArrayList<MoneyCategory>()
        database.query(MoneyCategories.TABLE, null, null, null, null, null, "${MoneyCategories.CREATED_AT}, rowid").use { c ->
            while (c.moveToNext()) {
                custom += MoneyCategory(
                    id = c.getString(c.getColumnIndexOrThrow(MoneyCategories.ID)),
                    side = if (c.intOf(MoneyCategories.INCOMING) != 0) MoneyCategory.Side.In else MoneyCategory.Side.Out,
                    name = c.getString(c.getColumnIndexOrThrow(MoneyCategories.NAME)),
                )
            }
        }
        return MoneyData(marks, business, custom)
    }

    private fun android.database.Cursor.mark() = MoneyMark(
        key = getString(getColumnIndexOrThrow(MoneyMarks.KEY)),
        category = stringOrNull(MoneyMarks.CATEGORY),
        payee = stringOrNull(MoneyMarks.PAYEE),
        card = stringOrNull(MoneyMarks.CARD),
        note = stringOrNull(MoneyMarks.NOTE),
        updatedAtMillis = longOf(MoneyMarks.UPDATED_AT),
    )
}
