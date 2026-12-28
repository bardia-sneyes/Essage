package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

internal const val TAG = "EssageData"

/**
 * The module's own small database: conversation flags, local block list, scheduled messages and
 * the spam lists.
 *
 * Versions: 1 first release; 2 adds the spam words, spam numbers and "not spam" tables, with the
 * words then seeded with curated defaults; 3 adds the per-sender one-time-code rules; 4 adds composer
 * drafts and starred messages; 5 adds a name per conversation (group names); 6 drops the curated
 * default spam words (the list now holds only the user's own); 7 rewrites stored participant,
 * block and one-time-code keys that contain Persian or Arabic-Indic digits to the ASCII form
 * [ParticipantKey] now produces; 8 adds the texts the ad filter learned from; 9 adds what the user
 * said about their money (labels, business accounts, own categories).
 *
 * Every change so far only adds tables or columns, or rewrites values, so the schema stays readable
 * by older code. That is why [onDowngrade] keeps the data instead of wiping it (see there). A change
 * that older code could not read must not rely on that: it would have to migrate in a way both
 * versions understand, or this policy has to change in the same commit.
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
        createSpamFeedbackTable(db)
        createMoneyTables(db)
        extendMoneyTables(db)
    }

    /**
     * An older app version was installed over a newer one. The default would throw and leave the
     * app unable to open its database; wiping would destroy drafts, mutes, the block list,
     * scheduled messages and spam lists to save nothing, since the schema only ever grew. So this
     * keeps everything: the file's version becomes [newVersion] and the older code ignores the
     * tables and columns it does not know. Upgrading again later re-runs the steps after
     * [newVersion], which are all safe to repeat.
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        Log.w(TAG, "Database downgrade $oldVersion -> $newVersion: keeping the data as it is")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createSpamTables(db)
        if (oldVersion < 3) createOtpRuleTable(db)
        if (oldVersion < 4) createMessageTables(db)
        if (oldVersion < 5 && !hasColumn(db, Prefs.TABLE, Prefs.NAME)) db.execSQL("ALTER TABLE ${Prefs.TABLE} ADD COLUMN ${Prefs.NAME} TEXT")
        if (oldVersion < 6) db.delete(SpamWords.TABLE, "${SpamWords.IS_DEFAULT} = 1", null)
        if (oldVersion < 7) rewriteNonAsciiKeys(db)
        if (oldVersion < 8) createSpamFeedbackTable(db)
        if (oldVersion < 9) createMoneyTables(db)
        if (oldVersion < 10) extendMoneyTables(db)
    }

    /** Version 10: names, splits and sides for one movement, names for accounts, and the user's looks and rules. */
    private fun extendMoneyTables(db: SQLiteDatabase) {
        fun add(table: String, column: String, type: String) {
            if (!hasColumn(db, table, column)) db.execSQL("ALTER TABLE $table ADD COLUMN $column $type")
        }
        add(MoneyMarks.TABLE, MoneyMarks.NAME, "TEXT")
        add(MoneyMarks.TABLE, MoneyMarks.PARTS, "TEXT")
        add(MoneyMarks.TABLE, MoneyMarks.BUSINESS, "INTEGER")
        add(MoneyAccounts.TABLE, MoneyAccounts.NAME, "TEXT")
        add(MoneyAccounts.TABLE, MoneyAccounts.LEFT_OUT, "INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${MoneyLooks.TABLE} (
                ${MoneyLooks.ID} TEXT PRIMARY KEY NOT NULL,
                ${MoneyLooks.NAME} TEXT,
                ${MoneyLooks.ICON} TEXT,
                ${MoneyLooks.HIDDEN} INTEGER NOT NULL,
                ${MoneyLooks.POSITION} INTEGER,
                ${MoneyLooks.LIMIT} INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${MoneyRules.TABLE} (
                ${MoneyRules.KIND} TEXT NOT NULL,
                ${MoneyRules.KEY} TEXT NOT NULL,
                ${MoneyRules.CATEGORY} TEXT,
                ${MoneyRules.CONTACT} TEXT,
                ${MoneyRules.TITLE} TEXT,
                PRIMARY KEY (${MoneyRules.KIND}, ${MoneyRules.KEY})
            )
            """.trimIndent(),
        )
    }

    /** Version 9: labels on bank movements, whose accounts are a business's, and the user's categories. */
    private fun createMoneyTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${MoneyMarks.TABLE} (
                ${MoneyMarks.KEY} TEXT PRIMARY KEY NOT NULL,
                ${MoneyMarks.CATEGORY} TEXT,
                ${MoneyMarks.PAYEE} TEXT,
                ${MoneyMarks.CARD} TEXT,
                ${MoneyMarks.NOTE} TEXT,
                ${MoneyMarks.UPDATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${MoneyAccounts.TABLE} (
                ${MoneyAccounts.KEY} TEXT PRIMARY KEY NOT NULL,
                ${MoneyAccounts.BUSINESS} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${MoneyCategories.TABLE} (
                ${MoneyCategories.ID} TEXT PRIMARY KEY NOT NULL,
                ${MoneyCategories.NAME} TEXT NOT NULL,
                ${MoneyCategories.INCOMING} INTEGER NOT NULL,
                ${MoneyCategories.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    /** Version 8: texts the user judged ("Spam" / "Not spam"), which the ad filter learns from. */
    private fun createSpamFeedbackTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${SpamFeedback.TABLE} (
                ${SpamFeedback.ID} INTEGER PRIMARY KEY AUTOINCREMENT,
                ${SpamFeedback.BODY} TEXT NOT NULL,
                ${SpamFeedback.SENDER} TEXT,
                ${SpamFeedback.HIDE} INTEGER NOT NULL,
                ${SpamFeedback.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    /**
     * Version 7: [ParticipantKey] used to treat a number typed with Persian digits as a sender id
     * and keep those digits in its key, so such keys (a muted or pinned conversation, a draft, a
     * rule) stopped matching the ASCII key of the same number. This gives the stored ones the key
     * they would get today. Keys that are already ASCII are not touched, and running it again
     * changes nothing.
     */
    private fun rewriteNonAsciiKeys(db: SQLiteDatabase) {
        // Comma-joined keys of a conversation, in tables where several rows may share one.
        rewriteKeys(db, Prefs.TABLE, Prefs.KEY, unique = false) { ParticipantKey.of(it.split(',')) }
        rewriteKeys(db, Drafts.TABLE, Drafts.KEY, unique = false) { ParticipantKey.of(it.split(',')) }
        // Single-address keys that are a primary key: a clash means the ASCII entry already exists.
        rewriteKeys(db, Blocked.TABLE, Blocked.KEY, unique = true) { ParticipantKey.normalize(it) }
        rewriteKeys(db, OtpRules.TABLE, OtpRules.KEY, unique = true) { ParticipantKey.normalize(it) }
    }

    private fun rewriteKeys(db: SQLiteDatabase, table: String, column: String, unique: Boolean, rekey: (String) -> String) {
        val stale = db.query(true, table, arrayOf(column), null, null, null, null, null, null).use { c ->
            buildList { while (c.moveToNext()) c.getString(0)?.takeIf(::hasNonAsciiDigit)?.let(::add) }
        }
        for (old in stale) {
            val fixed = rekey(old)
            if (fixed == old) continue
            val args = arrayOf(old)
            val values = ContentValues().apply { put(column, fixed) }
            db.updateWithOnConflict(table, values, "$column = ?", args, SQLiteDatabase.CONFLICT_IGNORE)
            // Unique tables skipped the row when the ASCII key was taken; that entry wins.
            if (unique) db.delete(table, "$column = ?", args)
        }
    }

    private fun hasNonAsciiDigit(key: String): Boolean = key.any { it !in '0'..'9' && Character.isDigit(it) }

    private fun hasColumn(db: SQLiteDatabase, table: String, column: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val name = c.getColumnIndexOrThrow("name")
            generateSequence { if (c.moveToNext()) c.getString(name) else null }.any { it == column }
        }

    /** Version 3: what the user said about a sender's codes ("That's not the code"). */
    private fun createOtpRuleTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${OtpRules.TABLE} (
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

    /** Version 2: the three spam lists. */
    private fun createSpamTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${SpamWords.TABLE} (
                ${SpamWords.KEY} TEXT PRIMARY KEY NOT NULL,
                ${SpamWords.PHRASE} TEXT NOT NULL,
                ${SpamWords.IS_DEFAULT} INTEGER NOT NULL,
                ${SpamWords.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${SpamSenders.TABLE} (
                ${SpamSenders.KEY} TEXT PRIMARY KEY NOT NULL,
                ${SpamSenders.PATTERN} TEXT NOT NULL,
                ${SpamSenders.IS_PREFIX} INTEGER NOT NULL,
                ${SpamSenders.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS ${SpamAllowed.TABLE} (
                ${SpamAllowed.KEY} TEXT PRIMARY KEY NOT NULL,
                ${SpamAllowed.ADDRESS} TEXT NOT NULL,
                ${SpamAllowed.CREATED_AT} INTEGER NOT NULL
            )
            """.trimIndent(),
        )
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
        /** 1 marked the curated defaults of versions 2-5; always 0 since version 6. */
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

    object SpamFeedback {
        const val TABLE = "spam_feedback"
        const val ID = "_id"
        const val BODY = "body"
        const val SENDER = "sender"
        const val HIDE = "hide"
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

    object MoneyMarks {
        const val TABLE = "money_marks"
        const val NAME = "name"
        const val PARTS = "parts"
        const val BUSINESS = "business"
        const val KEY = "movement_key"
        const val CATEGORY = "category"
        const val PAYEE = "payee"
        const val CARD = "card"
        const val NOTE = "note"
        const val UPDATED_AT = "updated_at"
    }

    object MoneyAccounts {
        const val TABLE = "money_accounts"
        const val NAME = "name"
        const val LEFT_OUT = "left_out"
        const val KEY = "account_key"
        const val BUSINESS = "business"
    }

    object MoneyLooks {
        const val TABLE = "money_looks"
        const val ID = "category_id"
        const val NAME = "name"
        const val ICON = "icon"
        const val HIDDEN = "hidden"
        const val POSITION = "position"
        const val LIMIT = "limit_rials"
    }

    object MoneyRules {
        const val TABLE = "money_rules"
        const val KIND = "kind"
        const val KEY = "rule_key"
        const val CATEGORY = "category"
        const val CONTACT = "contact"
        const val TITLE = "title"
    }

    object MoneyCategories {
        const val TABLE = "money_categories"
        const val ID = "category_id"
        const val NAME = "name"
        const val INCOMING = "incoming"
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
        const val VERSION = 10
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
