package com.essage.core.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.essage.core.data.DataDatabase.OtpRules
import com.essage.core.otp.SenderOtpRule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/** [OtpSenderRules] over the module database; the (small) table is kept in memory. */
internal class SqlOtpRules(
    private val db: DataDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : OtpSenderRules {

    private val state = MutableStateFlow<OtpRuleSet?>(null)

    override fun changes(): Flow<OtpRuleSet> = flow {
        current()
        emitAll(state.filterNotNull())
    }.flowOn(Dispatchers.IO)

    override fun current(): OtpRuleSet {
        state.value?.let { return it }
        synchronized(this) {
            state.value?.let { return it }
            return read().also { state.value = it }
        }
    }

    override suspend fun set(address: String, rule: SenderOtpRule) {
        val key = ParticipantKey.normalize(address)
        if (key.isEmpty()) return
        write {
            val values = ContentValues().apply {
                put(OtpRules.KEY, key)
                when (rule) {
                    SenderOtpRule.Never -> {
                        put(OtpRules.KIND, KIND_NEVER)
                        put(OtpRules.POSITION, 0)
                        put(OtpRules.LENGTH, 0)
                    }
                    is SenderOtpRule.Pick -> {
                        put(OtpRules.KIND, KIND_PICK)
                        put(OtpRules.POSITION, rule.index)
                        put(OtpRules.LENGTH, rule.length)
                    }
                }
                put(OtpRules.CREATED_AT, clock())
            }
            insertWithOnConflict(OtpRules.TABLE, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    override suspend fun clear(address: String) {
        val key = ParticipantKey.normalize(address)
        if (key.isEmpty()) return
        write { delete(OtpRules.TABLE, "${OtpRules.KEY} = ?", arrayOf(key)) }
    }

    private suspend fun write(block: SQLiteDatabase.() -> Unit) = withContext(Dispatchers.IO) {
        synchronized(this@SqlOtpRules) {
            val database = db.writableDatabase
            database.transaction { block() }
            state.value = read()
        }
    }

    private fun read(): OtpRuleSet {
        val rules = HashMap<String, SenderOtpRule>()
        db.readableDatabase.query(
            OtpRules.TABLE,
            arrayOf(OtpRules.KEY, OtpRules.KIND, OtpRules.POSITION, OtpRules.LENGTH),
            null, null, null, null, null,
        ).use { c ->
            while (c.moveToNext()) {
                rules[c.getString(0)] = if (c.getInt(1) == KIND_NEVER) {
                    SenderOtpRule.Never
                } else {
                    SenderOtpRule.Pick(c.getInt(2), c.getInt(3))
                }
            }
        }
        return OtpRuleSet(rules)
    }

    private companion object {
        const val KIND_NEVER = 0
        const val KIND_PICK = 1
    }
}
