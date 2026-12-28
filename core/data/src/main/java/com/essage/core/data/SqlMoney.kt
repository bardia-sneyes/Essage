package com.essage.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.essage.core.data.DataDatabase.MoneyAccounts
import com.essage.core.data.DataDatabase.MoneyCategories
import com.essage.core.data.DataDatabase.MoneyLooks
import com.essage.core.data.DataDatabase.MoneyMarks
import com.essage.core.data.DataDatabase.MoneyRules
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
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
        for (key in movements) change(key) { it.copy(category = category, parts = emptyList(), updatedAtMillis = clock()) }
    }

    // Not a choice of the user's, so the time of the last one stays.
    override suspend fun remember(movement: String, payee: String?, card: String?) {
        if (payee == null && card == null) return
        write { change(movement) { it.copy(payee = payee ?: it.payee, card = card ?: it.card) } }
    }

    override suspend fun note(movement: String, note: String?) = write {
        change(movement) { it.copy(note = note?.trim()?.ifEmpty { null }) }
    }

    override suspend fun split(movement: String, parts: List<MoneyPart>) = write {
        change(movement) { it.copy(category = parts.maxByOrNull { p -> p.rials }?.category, parts = parts.takeIf { p -> p.size > 1 }.orEmpty(), updatedAtMillis = clock()) }
    }

    override suspend fun name(movement: String, name: String?) = write { change(movement) { it.copy(name = name?.trim()?.ifEmpty { null }) } }

    override suspend fun setSide(movement: String, business: Boolean?) = write { change(movement) { it.copy(business = business) } }

    override suspend fun setBusiness(account: String, business: Boolean) = write { putAccount(account) { put(MoneyAccounts.BUSINESS, if (business) 1 else 0) } }

    override suspend fun nameAccount(account: String, name: String?) = write { putAccount(account) { put(MoneyAccounts.NAME, name?.trim()?.ifEmpty { null }) } }

    override suspend fun leaveOut(account: String, leftOut: Boolean) = write { putAccount(account) { put(MoneyAccounts.LEFT_OUT, if (leftOut) 1 else 0) } }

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
        delete(MoneyLooks.TABLE, "${MoneyLooks.ID} = ?", arrayOf(id))
        // A contact's cards and shops stay its own, without the label.
        delete(MoneyRules.TABLE, "${MoneyRules.CATEGORY} = ?", arrayOf(id))
        for (mark in read().marks.values) if (mark.category == id || mark.parts.any { it.category == id }) {
            change(mark.key) { it.copy(category = null, parts = emptyList()) }
        }
    }

    override suspend fun setLooks(looks: Collection<MoneyLook>) = write { looks.forEach { putLook(it) } }

    override suspend fun mergeCategory(from: String, into: String) = write {
        val here = read()
        val target = here.categories.firstOrNull { it.id == into } ?: return@write
        val old = here.categories.firstOrNull { it.id == from } ?: return@write
        if (old.id == target.id || old.side != target.side) return@write
        for (mark in here.marks.values) if (mark.category == from || mark.parts.any { it.category == from }) {
            val parts = mark.parts.groupBy { if (it.category == from) into else it.category }.map { (id, ones) -> MoneyPart(id, ones.sumOf { it.rials }) }
            change(mark.key) { it.copy(category = if (it.category == from) into else it.category, parts = parts.takeIf { p -> p.size > 1 }.orEmpty()) }
        }
        update(MoneyRules.TABLE, ContentValues().apply { put(MoneyRules.CATEGORY, into) }, "${MoneyRules.CATEGORY} = ?", arrayOf(from))
        if (here.custom.any { it.id == from }) {
            delete(MoneyCategories.TABLE, "${MoneyCategories.ID} = ?", arrayOf(from))
            delete(MoneyLooks.TABLE, "${MoneyLooks.ID} = ?", arrayOf(from))
        } else {
            putLook((here.looks[from] ?: MoneyLook(from)).copy(hidden = true, limitRials = null))
        }
    }

    override suspend fun putRules(rules: Collection<MoneyRule>) = write { rules.forEach { putRule(it) } }

    override suspend fun removeRule(kind: MoneyRule.Kind, key: String) = write {
        delete(MoneyRules.TABLE, "${MoneyRules.KIND} = ? AND ${MoneyRules.KEY} = ?", arrayOf(kind.name, key))
    }

    override suspend fun clearLabels() = write {
        for (mark in read().marks.values) change(mark.key) { it.copy(category = null, parts = emptyList()) }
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
                putAccount(account) { put(MoneyAccounts.BUSINESS, if (business) 1 else 0) }
                added++
            }
            for ((account, name) in backup.accountNames) if (account !in here.accountNames) {
                putAccount(account) { put(MoneyAccounts.NAME, name) }
                added++
            }
            for (account in backup.leftOut) if (account !in here.business && account !in here.leftOut) {
                putAccount(account) { put(MoneyAccounts.LEFT_OUT, 1) }
                added++
            }
            for (look in backup.looks.values) if (look.id !in here.looks) {
                putLook(look)
                added++
            }
            for (rule in backup.rules) if (here.rule(rule.kind, rule.key) == null) {
                putRule(rule)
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
        if (next.isEmpty) {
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
            put(MoneyMarks.NAME, mark.name)
            put(MoneyMarks.PARTS, mark.parts.joinToString(",") { "${it.category}:${it.rials}" }.ifEmpty { null })
            put(MoneyMarks.BUSINESS, mark.business?.let { if (it) 1 else 0 })
        }
        insertWithOnConflict(MoneyMarks.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Changes one thing about an account and leaves the rest. */
    private fun SQLiteDatabase.putAccount(account: String, change: ContentValues.() -> Unit) {
        val fresh = ContentValues().apply {
            put(MoneyAccounts.KEY, account)
            put(MoneyAccounts.BUSINESS, 0)
        }
        insertWithOnConflict(MoneyAccounts.TABLE, null, fresh, SQLiteDatabase.CONFLICT_IGNORE)
        update(MoneyAccounts.TABLE, ContentValues().apply(change), "${MoneyAccounts.KEY} = ?", arrayOf(account))
    }

    private fun SQLiteDatabase.putLook(look: MoneyLook) {
        val values = ContentValues().apply {
            put(MoneyLooks.ID, look.id)
            put(MoneyLooks.NAME, look.name)
            put(MoneyLooks.ICON, look.icon)
            put(MoneyLooks.HIDDEN, if (look.hidden) 1 else 0)
            put(MoneyLooks.POSITION, look.position)
            put(MoneyLooks.LIMIT, look.limitRials)
        }
        insertWithOnConflict(MoneyLooks.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun SQLiteDatabase.putRule(rule: MoneyRule) {
        val values = ContentValues().apply {
            put(MoneyRules.KIND, rule.kind.name)
            put(MoneyRules.KEY, rule.key)
            put(MoneyRules.CATEGORY, rule.category)
            put(MoneyRules.CONTACT, rule.contact)
            put(MoneyRules.TITLE, rule.title)
        }
        insertWithOnConflict(MoneyRules.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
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
        val names = HashMap<String, String>()
        val leftOut = HashSet<String>()
        database.query(MoneyAccounts.TABLE, null, null, null, null, null, null).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(c.getColumnIndexOrThrow(MoneyAccounts.KEY))
                business[key] = c.intOf(MoneyAccounts.BUSINESS) != 0
                c.stringOrNull(MoneyAccounts.NAME)?.let { names[key] = it }
                if (c.intOf(MoneyAccounts.LEFT_OUT) != 0) leftOut += key
            }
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
        val looks = LinkedHashMap<String, MoneyLook>()
        database.query(MoneyLooks.TABLE, null, null, null, null, null, null).use { c ->
            while (c.moveToNext()) {
                val look = MoneyLook(
                    id = c.getString(c.getColumnIndexOrThrow(MoneyLooks.ID)),
                    name = c.stringOrNull(MoneyLooks.NAME),
                    icon = c.stringOrNull(MoneyLooks.ICON),
                    hidden = c.intOf(MoneyLooks.HIDDEN) != 0,
                    position = c.stringOrNull(MoneyLooks.POSITION)?.toInt(),
                    limitRials = c.stringOrNull(MoneyLooks.LIMIT)?.toLong(),
                )
                looks[look.id] = look
            }
        }
        val rules = ArrayList<MoneyRule>()
        database.query(MoneyRules.TABLE, null, null, null, null, null, "rowid").use { c ->
            while (c.moveToNext()) {
                // A kind only a later version knows.
                val kind = MoneyRule.Kind.entries.firstOrNull { it.name == c.stringOrNull(MoneyRules.KIND) } ?: continue
                rules += MoneyRule(
                    kind = kind,
                    key = c.getString(c.getColumnIndexOrThrow(MoneyRules.KEY)),
                    category = c.stringOrNull(MoneyRules.CATEGORY),
                    contact = c.stringOrNull(MoneyRules.CONTACT),
                    title = c.stringOrNull(MoneyRules.TITLE),
                )
            }
        }
        return MoneyData(marks, business, custom, names, leftOut, looks, rules)
    }

    private fun android.database.Cursor.mark() = MoneyMark(
        key = getString(getColumnIndexOrThrow(MoneyMarks.KEY)),
        category = stringOrNull(MoneyMarks.CATEGORY),
        payee = stringOrNull(MoneyMarks.PAYEE),
        card = stringOrNull(MoneyMarks.CARD),
        note = stringOrNull(MoneyMarks.NOTE),
        updatedAtMillis = longOf(MoneyMarks.UPDATED_AT),
        name = stringOrNull(MoneyMarks.NAME),
        parts = stringOrNull(MoneyMarks.PARTS).orEmpty().split(',').mapNotNull { part ->
            part.substringAfterLast(':').toLongOrNull()?.let { MoneyPart(part.substringBeforeLast(':'), it) }
        },
        business = stringOrNull(MoneyMarks.BUSINESS)?.let { it != "0" },
    )
}
