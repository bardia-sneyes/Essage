package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal const val TAG = "EssageData"

/** The module's own small database: conversation flags, local block list, scheduled messages. */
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
                ${Prefs.ORPHANED_AT} INTEGER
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the first; future migrations go here.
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

    companion object {
        const val NAME = "essage_data.db"
        const val VERSION = 1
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
