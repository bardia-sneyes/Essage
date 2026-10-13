package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.essage.core.intelligence.SpamDefaults
import com.essage.core.intelligence.SpamFilter

internal const val TAG = "EssageData"

/**
 * The module's own small database: conversation flags, local block list, scheduled messages and
 * the spam lists.
 *
 * Versions: 1 first release; 2 adds the spam words, spam numbers and "not spam" tables, with the
 * words seeded from [SpamDefaults]; 3 adds the per-sender one-time-code rules; 4 adds composer
 * drafts and starred messages; 5 adds a name per conversation (group names).
 */
internal class DataDatabase(context: Context) :
    SQLiteOpenHelper(context, NAME, null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${Prefs.TABLE} (
                ${Prefs.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${Prefs.THREAD_ID} INTEGER NOT NULL,
                ${Prefs.KEY} TEXT NOT NULL,
                ${Prefs.PINNED_AT} INTEGER,
                ${Prefs.ARCHIVED_AT} INTEGER,
                ${Prefs.MUTED_UNTIL} INTEGER,
                ${Prefs.ORPHANED_AT} INTEGER,
                ${Prefs.NAME} TEXT
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE ${Blocked.TABLE} (
                ${Blocked.KEY} TEXT PRIMARY KEY NOT NULL,
                ${Blocked.ADDRESS} TEXT NOT NULL,
                ${Blocked.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE ${Scheduled.TABLE} (
                ${Scheduled.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${Scheduled.ADDRESSES} TEXT NOT NULL,
                ${Scheduled.TEXT} TEXT NOT NULL,
                ${Scheduled.ATTACHMENTS} TEXT NOT NULL,
                ${Scheduled.SEND_AT} INTEGER NOT NULL,
                ${Scheduled.SUBSCRIPTION_ID} INTEGER NOT NULL,
                ${Scheduled.STATE} INTEGER NOT NULL,
                ${Scheduled.CREATED_AT} INTEGER NOT NULL,
                ${Scheduled.ERROR} TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX scheduled_due ON ${Scheduled.TABLE} (${Scheduled.STATE}, ${Scheduled.SEND_AT})")
        createSpamTables(db)
        createOtpRuleTable(db)
        createMessageTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createSpamTables(db)
        if (oldVersion < 3) createOtpRuleTable(db)
        if (oldVersion < 4) createMessageTables(db)
        if (oldVersion < 5 && !hasColumn(db, Prefs.TABLE, Prefs.NAME)) db.execSQL("ALTER TABLE ${Prefs.TABLE} ADD COLUMN ${Prefs.NAME} TEXT")
    }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val name = c.getColumnIndexOrThrow("name")
            generateSequence { if (c.moveToNext()) c.getString(name) else null }.any { it == column }
        }

    /** Version 3: what the user said about a sender's codes ("That's not the code"). */
    private fun createOtpRuleTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${OtpRules.TABLE} (
                ${OtpRules.KEY} TEXT PRIMARY KEY NOT NULL,
                ${OtpRules.KIND} INTEGER NOT NULL,
                ${OtpRules.POSITION} INTEGER NOT NULL,
                ${OtpRules.LENGTH} INTEGER NOT NULL,
                ${OtpRules.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    /** Version 4: unsent composer text per conversation, and the user's starred messages. */
    private fun createMessageTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${Drafts.TABLE} (
                ${Drafts.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${Drafts.THREAD_ID} INTEGER NOT NULL,
                ${Drafts.KEY} TEXT NOT NULL,
                ${Drafts.ADDRESSES} TEXT NOT NULL,
                ${Drafts.TEXT} TEXT NOT NULL,
                ${Drafts.UPDATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${Starred.TABLE} (
                ${Starred.KEY} TEXT PRIMARY KEY NOT NULL,
                ${Starred.MESSAGE_ID} INTEGER NOT NULL,
                ${Starred.IS_MMS} INTEGER NOT NULL,
                ${Starred.THREAD_ID} INTEGER NOT NULL,
                ${Starred.ADDRESS} TEXT NOT NULL,
                ${Starred.TITLE} TEXT NOT NULL,
                ${Starred.TEXT} TEXT NOT NULL,
                ${Starred.OUTGOING} INTEGER NOT NULL,
                ${Starred.DATE} INTEGER NOT NULL,
                ${Starred.STARRED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    /** Version 2: the three spam lists, words seeded with the curated defaults. */
    private fun createSpamTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ${SpamWords.TABLE} (
                ${SpamWords.KEY} TEXT PRIMARY KEY NOT NULL,
                ${SpamWords.PHRASE} TEXT NOT NULL,
                ${SpamWords.IS_DEFAULT} INTEGER NOT NULL,
                ${SpamWords.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE ${SpamSenders.TABLE} (
                ${SpamSenders.KEY} TEXT PRIMARY KEY NOT NULL,
                ${SpamSenders.PATTERN} TEXT NOT NULL,
                ${SpamSenders.IS_PREFIX} INTEGER NOT NULL,
                ${SpamSenders.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE ${SpamAllowed.TABLE} (
                ${SpamAllowed.KEY} TEXT PRIMARY KEY NOT NULL,
                ${SpamAllowed.ADDRESS} TEXT NOT NULL,
                ${SpamAllowed.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        seedSpamWords(db, System.currentTimeMillis())
    }

    object Prefs {
        const val TABLE = "conversation_prefs"
        const val ID = "_id"
        const val THREAD_ID = "thread_id"
        const val KEY = "participant_key"
        const val PINNED_AT = "pinned_at"
        const val ARCHIVED_AT = "archived_at"
        const val MUTED_UNTIL = "muted_until"
        const val ORPHANED_AT = "orphaned_at"
        const val NAME = "name"
    }

    object Blocked {
        const val TABLE = "blocked_local"
        const val KEY = "address_key"
        const val ADDRESS = "address"
        const val CREATED_AT = "created_at"
    }

    object Scheduled {
        const val TABLE = "scheduled_messages"
        const val ID = "_id"
        const val ADDRESSES = "addresses"
        const val TEXT = "body"
        const val ATTACHMENTS = "attachments"
        const val SEND_AT = "send_at"
        const val SUBSCRIPTION_ID = "sub_id"
        const val STATE = "state"
        const val CREATED_AT = "created_at"
        const val ERROR = "error"
    }

    object SpamWords {
        const val TABLE = "spam_words"
        const val KEY = "word_key"
        const val PHRASE = "phrase"
        const val IS_DEFAULT = "is_default"
        const val CREATED_AT = "created_at"
    }

    object SpamSenders {
        const val TABLE = "spam_senders"
        const val KEY = "pattern_key"
        const val PATTERN = "pattern"
        const val IS_PREFIX = "is_prefix"
        const val CREATED_AT = "created_at"
    }

    object SpamAllowed {
        const val TABLE = "spam_allowed"
        const val KEY = "pattern_key"
        const val ADDRESS = "address"
        const val CREATED_AT = "created_at"
    }

    object OtpRules {
        const val TABLE = "otp_sender_rules"
        const val KEY = "sender_key"
        const val KIND = "kind"
        const val POSITION = "position"
        const val LENGTH = "length"
        const val CREATED_AT = "created_at"
    }

    object Drafts {
        const val TABLE = "message_drafts"
        const val ID = "_id"
        const val THREAD_ID = "thread_id"
        const val KEY = "participant_key"
        const val ADDRESSES = "addresses"
        const val TEXT = "body"
        const val UPDATED_AT = "updated_at"
    }

    object Starred {
        const val TABLE = "starred_messages"
        const val KEY = "message_key"
        const val MESSAGE_ID = "message_id"
        const val IS_MMS = "is_mms"
        const val THREAD_ID = "thread_id"
        const val ADDRESS = "address"
        const val TITLE = "title"
        const val TEXT = "body"
        const val OUTGOING = "outgoing"
        const val DATE = "date"
        const val STARRED_AT = "starred_at"
    }

    companion object {
        const val NAME = "essage_data.db"
        const val VERSION = 5

        /** Inserts every default word that is missing; returns how many were added. */
        fun seedSpamWords(db: SQLiteDatabase, now: Long): Int {
            var added = 0
            db.transaction {
                for (phrase in SpamDefaults.WORDS) {
                    val values = ContentValues().apply {
                        put(SpamWords.KEY, SpamFilter.normalizeWord(phrase))
                        put(SpamWords.PHRASE, phrase)
                        put(SpamWords.IS_DEFAULT, 1)
                        put(SpamWords.CREATED_AT, now)
                    }
                    if (insertWithOnConflict(SpamWords.TABLE, null, values, SQLiteDatabase.CONFLICT_IGNORE) != -1L) added++
                }
            }
            return added
        }
    }
}

internal inline fun SQLiteDatabase.transaction(block: SQLiteDatabase.() -> Unit) {
    beginTransaction()
    try {
        block()
        setTransactionSuccessful()
    } finally {
        endTransaction()
    }
}

internal fun Cursor.longOrNull(column: String): Long? {
    val index = getColumnIndexOrThrow(column)
    return if (isNull(index)) null else getLong(index)
}

internal fun Cursor.longOf(column: String): Long = getLong(getColumnIndexOrThrow(column))

internal fun Cursor.intOf(column: String): Int = getInt(getColumnIndexOrThrow(column))

internal fun Cursor.stringOrNull(column: String): String? {
    val index = getColumnIndex(column)
    return if (index < 0 || isNull(index)) null else getString(index)
}

internal fun ContentValues.putOrNull(key: String, value: Long?) {
    if (value == null) putNull(key) else put(key, value)
}
