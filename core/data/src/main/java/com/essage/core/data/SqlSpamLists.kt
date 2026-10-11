package com.essage.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.essage.core.data.DataDatabase.SpamAllowed
import com.essage.core.data.DataDatabase.SpamSenders
import com.essage.core.data.DataDatabase.SpamWords
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamDefaults
import com.essage.core.intelligence.SpamFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** [SpamLists] over the module database; the whole state is kept in memory (the lists are small). */
internal class SqlSpamLists(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : SpamLists {

    private val state = MutableStateFlow<SpamListsState?>(null)

    override fun changes(): Flow<SpamListsState> = flow {
        current()
        emitAll(state.filterNotNull())
    }.flowOn(Dispatchers.IO)

    override fun current(): SpamListsState {
        state.value?.let { return it }
        synchronized(this) {
            state.value?.let { return it }
            return read().also { state.value = it }
        }
    }

    override suspend fun addWord(phrase: String): Boolean = write {
        val trimmed = phrase.trim().replace(Regex("\\s+"), " ")
        val key = SpamFilter.normalizeWord(trimmed)
        if (key.isEmpty()) return@write false
        insertWord(this, trimmed, key, SpamDefaults.isDefault(trimmed))
        true
    }

    override suspend fun removeWord(phrase: String) {
        write { delete(SpamWords.TABLE, "${SpamWords.KEY} = ?", arrayOf(SpamFilter.normalizeWord(phrase))) }
    }

    override suspend fun restoreDefaultWords(): Int = write { DataDatabase.seedSpamWords(this, clock()) }

    override suspend fun addSender(pattern: SenderPattern): Boolean = write {
        if (pattern.key.isEmpty()) return@write false
        if (!pattern.isPrefix) deleteMatching(this, SpamAllowed.TABLE, SpamAllowed.KEY, readAllowed(this), pattern.value)
        insertPattern(this, SpamSenders.TABLE, pattern, prefixColumn = true)
        true
    }

    override suspend fun removeSender(pattern: SenderPattern) {
        write { delete(SpamSenders.TABLE, "${SpamSenders.KEY} = ?", arrayOf(pattern.key)) }
    }

    override suspend fun addAllowed(pattern: SenderPattern): Boolean = write {
        if (pattern.key.isEmpty()) return@write false
        if (!pattern.isPrefix) deleteMatching(this, SpamSenders.TABLE, SpamSenders.KEY, readSenders(this), pattern.value)
        insertPattern(this, SpamAllowed.TABLE, pattern, prefixColumn = false)
        true
    }

    override suspend fun removeAllowed(pattern: SenderPattern) {
        write { delete(SpamAllowed.TABLE, "${SpamAllowed.KEY} = ?", arrayOf(pattern.key)) }
    }

    // region Backup support

    internal fun backup(): BackupSpam {
        val s = current()
        return BackupSpam(
            words = s.words.map { it.phrase },
            removedDefaults = s.removedDefaults,
            senders = s.senders.map { SpamSenderRecord(it.value, it.isPrefix) },
            allowed = s.allowed.map { SpamSenderRecord(it.value, it.isPrefix) },
        )
    }

    /**
     * Merges a backup into the lists: its words, senders and allowed senders are added, and the
     * defaults it had removed are removed here too. Returns how many entries changed.
     */
    internal suspend fun restore(backup: BackupSpam): Int = write {
        var changed = 0
        for (phrase in backup.words) {
            val key = SpamFilter.normalizeWord(phrase)
            if (key.isNotEmpty() && insertWord(this, phrase.trim(), key, SpamDefaults.isDefault(phrase))) changed++
        }
        for (phrase in backup.removedDefaults) {
            changed += delete(SpamWords.TABLE, "${SpamWords.KEY} = ? AND ${SpamWords.IS_DEFAULT} = 1", arrayOf(SpamFilter.normalizeWord(phrase)))
        }
        for (r in backup.senders) {
            val p = SenderPattern(r.pattern, r.isPrefix)
            if (p.key.isNotEmpty() && insertPattern(this, SpamSenders.TABLE, p, prefixColumn = true)) changed++
        }
        for (r in backup.allowed) {
            val p = SenderPattern(r.pattern, r.isPrefix)
            if (p.key.isNotEmpty() && insertPattern(this, SpamAllowed.TABLE, p, prefixColumn = false)) changed++
        }
        changed
    }

    // endregion

    /** Runs [block] in a transaction on the IO dispatcher and publishes the new state. */
    private suspend fun <T> write(block: SQLiteDatabase.() -> T): T = withContext(Dispatchers.IO) {
        synchronized(this@SqlSpamLists) {
            val database = db.writableDatabase
            var result: T? = null
            database.transaction { result = block() }
            state.value = read()
            @Suppress("UNCHECKED_CAST")
            result as T
        }
    }

    private fun insertWord(db: SQLiteDatabase, phrase: String, key: String, isDefault: Boolean): Boolean {
        val values = ContentValues().apply {
            put(SpamWords.KEY, key)
            put(SpamWords.PHRASE, phrase)
            put(SpamWords.IS_DEFAULT, if (isDefault) 1 else 0)
            put(SpamWords.CREATED_AT, clock())
        }
        return db.insertWithOnConflict(SpamWords.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    private fun insertPattern(db: SQLiteDatabase, table: String, pattern: SenderPattern, prefixColumn: Boolean): Boolean {
        val values = ContentValues().apply {
            if (prefixColumn) {
                put(SpamSenders.KEY, pattern.key)
                put(SpamSenders.PATTERN, pattern.value)
                put(SpamSenders.IS_PREFIX, if (pattern.isPrefix) 1 else 0)
                put(SpamSenders.CREATED_AT, clock())
            } else {
                // The allow list stores prefixes with their trailing star.
                put(SpamAllowed.KEY, pattern.key)
                put(SpamAllowed.ADDRESS, if (pattern.isPrefix) "${pattern.value}*" else pattern.value)
                put(SpamAllowed.CREATED_AT, clock())
            }
        }
        return db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    /** Deletes the exact entries of [table] that match [address]. */
    private fun deleteMatching(db: SQLiteDatabase, table: String, keyColumn: String, entries: List<SenderPattern>, address: String) {
        entries.filter { !it.isPrefix && it.matches(address) }
            .forEach { db.delete(table, "$keyColumn = ?", arrayOf(it.key)) }
    }

    private fun read(): SpamListsState {
        val database = db.readableDatabase
        val words = database.query(
            SpamWords.TABLE,
            arrayOf(SpamWords.PHRASE, SpamWords.IS_DEFAULT),
            null, null, null, null,
            "${SpamWords.IS_DEFAULT} ASC, ${SpamWords.CREATED_AT} DESC, ${SpamWords.PHRASE} ASC",
        ).use { c ->
            buildList { while (c.moveToNext()) add(SpamWord(c.getString(0), c.getInt(1) != 0)) }
        }
        return SpamListsState(words, readSenders(database), readAllowed(database))
    }

    private fun readSenders(database: SQLiteDatabase): List<SenderPattern> = database.query(
        SpamSenders.TABLE,
        arrayOf(SpamSenders.PATTERN, SpamSenders.IS_PREFIX),
        null, null, null, null,
        "${SpamSenders.CREATED_AT} DESC, ${SpamSenders.PATTERN} ASC",
    ).use { c ->
        buildList { while (c.moveToNext()) add(SenderPattern(c.getString(0), c.getInt(1) != 0)) }
    }

    private fun readAllowed(database: SQLiteDatabase): List<SenderPattern> = database.query(
        SpamAllowed.TABLE,
        arrayOf(SpamAllowed.ADDRESS),
        null, null, null, null,
        "${SpamAllowed.CREATED_AT} DESC, ${SpamAllowed.ADDRESS} ASC",
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                val raw = c.getString(0)
                add(if (raw.endsWith("*")) SenderPattern(raw.dropLast(1), true) else SenderPattern(raw))
            }
        }
    }
}
