package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * [DataDatabase] opened over files written by every earlier schema version, and its downgrade
 * policy. The old schemas are spelled out here as they shipped, so a change to the current one
 * cannot silently change what an upgrade is tested against.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DataDatabaseMigrationTest {

    private lateinit var context: Context
    private val opened = ArrayList<SQLiteOpenHelper>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        context.deleteDatabase(DataDatabase.NAME)
    }

    private fun current() = DataDatabase(context).also { opened += it }

    /** Creates the file as schema [version] shipped it, with one row of data in each table it had. */
    private fun writeVersion(version: Int) {
        val helper = object : SQLiteOpenHelper(context, DataDatabase.NAME, null, version) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE conversation_prefs (_id INTEGER PRIMARY KEY AUTOINCREMENT, thread_id INTEGER NOT NULL, " +
                        "participant_key TEXT NOT NULL, pinned_at INTEGER, archived_at INTEGER, muted_until INTEGER, orphaned_at INTEGER" +
                        (if (version >= 5) ", name TEXT" else "") + ")",
                )
                db.execSQL("CREATE TABLE blocked_local (address_key TEXT PRIMARY KEY NOT NULL, address TEXT NOT NULL, created_at INTEGER NOT NULL)")
                db.execSQL(
                    "CREATE TABLE scheduled_messages (_id INTEGER PRIMARY KEY AUTOINCREMENT, addresses TEXT NOT NULL, body TEXT NOT NULL, " +
                        "attachments TEXT NOT NULL, send_at INTEGER NOT NULL, sub_id INTEGER NOT NULL, state INTEGER NOT NULL, " +
                        "created_at INTEGER NOT NULL, error TEXT)",
                )
                db.execSQL("CREATE INDEX scheduled_due ON scheduled_messages (state, send_at)")
                if (version >= 2) {
                    db.execSQL("CREATE TABLE spam_words (word_key TEXT PRIMARY KEY NOT NULL, phrase TEXT NOT NULL, is_default INTEGER NOT NULL, created_at INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE spam_senders (pattern_key TEXT PRIMARY KEY NOT NULL, pattern TEXT NOT NULL, is_prefix INTEGER NOT NULL, created_at INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE spam_allowed (pattern_key TEXT PRIMARY KEY NOT NULL, address TEXT NOT NULL, created_at INTEGER NOT NULL)")
                }
                if (version >= 3) {
                    db.execSQL(
                        "CREATE TABLE otp_sender_rules (sender_key TEXT PRIMARY KEY NOT NULL, kind INTEGER NOT NULL, " +
                            "position INTEGER NOT NULL, length INTEGER NOT NULL, created_at INTEGER NOT NULL)",
                    )
                }
                if (version >= 4) {
                    db.execSQL(
                        "CREATE TABLE message_drafts (_id INTEGER PRIMARY KEY AUTOINCREMENT, thread_id INTEGER NOT NULL, " +
                            "participant_key TEXT NOT NULL, addresses TEXT NOT NULL, body TEXT NOT NULL, updated_at INTEGER NOT NULL)",
                    )
                    db.execSQL(
                        "CREATE TABLE starred_messages (message_key TEXT PRIMARY KEY NOT NULL, message_id INTEGER NOT NULL, " +
                            "is_mms INTEGER NOT NULL, thread_id INTEGER NOT NULL, address TEXT NOT NULL, title TEXT NOT NULL, " +
                            "body TEXT NOT NULL, outgoing INTEGER NOT NULL, date INTEGER NOT NULL, starred_at INTEGER NOT NULL)",
                    )
                }
                if (version >= 9) {
                    db.execSQL("CREATE TABLE money_marks (movement_key TEXT PRIMARY KEY NOT NULL, category TEXT, payee TEXT, card TEXT, note TEXT, updated_at INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE money_accounts (account_key TEXT PRIMARY KEY NOT NULL, business INTEGER NOT NULL)")
                    db.execSQL("CREATE TABLE money_categories (category_id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, incoming INTEGER NOT NULL, created_at INTEGER NOT NULL)")
                }
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.use { h ->
            val db = h.writableDatabase
            db.insert("blocked_local", null, values("address_key" to "spam-co", "address" to "SPAM-CO", "created_at" to 1L))
            db.insert("conversation_prefs", null, values("thread_id" to 7L, "participant_key" to "5550100199", "pinned_at" to 10L))
            db.insert(
                "scheduled_messages", null,
                values(
                    "addresses" to "[\"+15550100199\"]", "body" to "later", "attachments" to "[]", "send_at" to 5L,
                    "sub_id" to -1, "state" to 0, "created_at" to 1L,
                ),
            )
            if (version >= 2) db.insert("spam_words", null, values("word_key" to "mine", "phrase" to "mine", "is_default" to 0, "created_at" to 1L))
            if (version in 2..5) db.insert("spam_words", null, values("word_key" to "default", "phrase" to "default", "is_default" to 1, "created_at" to 1L))
            if (version >= 2) db.insert("spam_senders", null, values("pattern_key" to "scam", "pattern" to "SCAM", "is_prefix" to 0, "created_at" to 1L))
            if (version >= 3) db.insert("otp_sender_rules", null, values("sender_key" to "bank", "kind" to 1, "position" to 0, "length" to 6, "created_at" to 1L))
            if (version >= 4) {
                db.insert("message_drafts", null, values("thread_id" to 3L, "participant_key" to "5550100199", "addresses" to "+15550100199", "body" to "draft", "updated_at" to 1L))
                db.insert(
                    "starred_messages", null,
                    values(
                        "message_key" to "sms-1", "message_id" to 1L, "is_mms" to 0, "thread_id" to 3L, "address" to "+15550100199",
                        "title" to "Mara", "body" to "keep", "outgoing" to 0, "date" to 1L, "starred_at" to 2L,
                    ),
                )
            }
            if (version >= 5) db.update("conversation_prefs", values("name" to "Family"), null, null)
            if (version >= 9) {
                db.insert("money_marks", null, values("movement_key" to "k", "category" to "fun", "updated_at" to 1L))
                db.insert("money_accounts", null, values("account_key" to "Saman|1", "business" to 1))
            }
        }
    }

    private fun values(vararg pairs: Pair<String, Any>) = ContentValues().apply {
        for ((k, v) in pairs) when (v) {
            is Long -> put(k, v)
            is Int -> put(k, v)
            else -> put(k, v.toString())
        }
    }

    private fun SQLiteDatabase.count(table: String, where: String? = null): Int =
        query(table, null, where, null, null, null, null).use { it.count }

    private fun SQLiteDatabase.strings(table: String, column: String): List<String> =
        query(table, arrayOf(column), null, null, null, null, column).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    @Test
    fun `every historical version upgrades to the current schema and keeps its data`() {
        for (version in 1 until DataDatabase.VERSION) {
            context.deleteDatabase(DataDatabase.NAME)
            writeVersion(version)
            val db = current().writableDatabase
            val label = "from version $version"

            assertEquals(label, DataDatabase.VERSION, db.version)
            assertEquals(label, listOf("SPAM-CO"), db.strings("blocked_local", "address"))
            assertEquals(label, listOf("5550100199"), db.strings("conversation_prefs", "participant_key"))
            assertEquals(label, listOf("later"), db.strings("scheduled_messages", "body"))
            // Columns and tables of every later version exist and work.
            db.query("conversation_prefs", arrayOf("name"), null, null, null, null, null).use { c ->
                assertTrue(label, c.moveToFirst())
                assertEquals(label, if (version >= 5) "Family" else null, c.getString(0))
            }
            for (table in listOf("spam_words", "spam_senders", "spam_allowed", "otp_sender_rules", "message_drafts", "starred_messages", "money_marks", "money_accounts", "money_categories", "money_looks", "money_rules")) {
                db.count(table)
            }
            db.query("money_marks", arrayOf("name", "parts", "business"), null, null, null, null, null).close()
            db.query("money_accounts", arrayOf("name", "left_out"), null, null, null, null, null).close()
            assertEquals(label, if (version >= 2) listOf("mine") else emptyList<String>(), db.strings("spam_words", "phrase"))
            assertEquals(label, if (version >= 2) 1 else 0, db.count("spam_senders"))
            assertEquals(label, if (version >= 3) 1 else 0, db.count("otp_sender_rules"))
            assertEquals(label, if (version >= 4) listOf("draft") else emptyList<String>(), db.strings("message_drafts", "body"))
            assertEquals(label, if (version >= 4) 1 else 0, db.count("starred_messages"))
            assertEquals(label, if (version >= 9) listOf("fun") else emptyList<String>(), db.strings("money_marks", "category"))
            assertEquals(label, if (version >= 9) 1 else 0, db.count("money_accounts", "business = 1 AND left_out = 0"))
            opened.forEach { it.close() }
            opened.clear()
        }
    }

    @Test
    fun `keys saved with persian or arabic digits are rewritten to the ascii key`() {
        writeVersion(6)
        SQLiteDatabaseHelper(context, 6).use { h ->
            val db = h.writableDatabase
            // The key of a muted number typed on a Persian keyboard, as the old normalize wrote it,
            // a group key mixing both kinds, and one that is already fine.
            db.insert("conversation_prefs", null, values("thread_id" to 8L, "participant_key" to "۰۹۱۲۱۲۳۴۵۶۷", "muted_until" to 9L))
            db.insert("conversation_prefs", null, values("thread_id" to 9L, "participant_key" to "+٩٨٩١٢١٢٣٤٥٦٧,bank", "muted_until" to 9L))
            db.insert("message_drafts", null, values("thread_id" to 4L, "participant_key" to "۰۹۱۲۱۲۳۴۵۶۷", "addresses" to "۰۹۱۲۱۲۳۴۵۶۷", "body" to "hi", "updated_at" to 3L))
            db.insert("blocked_local", null, values("address_key" to "۰۹۱۲۱۲۳۴۵۶۷", "address" to "۰۹۱۲۱۲۳۴۵۶۷", "created_at" to 1L))
            // The ASCII entry of the same number already exists: it wins, the stale one goes.
            db.insert("blocked_local", null, values("address_key" to "9121234567", "address" to "09121234567", "created_at" to 2L))
            db.insert("otp_sender_rules", null, values("sender_key" to "۱۲۳۴۵", "kind" to 1, "position" to 0, "length" to 6, "created_at" to 1L))
        }
        val db = current().writableDatabase

        assertEquals(
            listOf("5550100199", "9121234567", "9121234567,bank"),
            db.strings("conversation_prefs", "participant_key"),
        )
        assertEquals(listOf("5550100199", "9121234567"), db.strings("message_drafts", "participant_key"))
        assertEquals(listOf("09121234567", "SPAM-CO").sorted(), db.strings("blocked_local", "address").sorted())
        assertEquals(listOf("12345", "bank"), db.strings("otp_sender_rules", "sender_key"))
    }

    /** Reopens the version-[version] file written by [writeVersion] for adding rows. */
    private class SQLiteDatabaseHelper(context: Context, version: Int) :
        SQLiteOpenHelper(context, DataDatabase.NAME, null, version) {
        override fun onCreate(db: SQLiteDatabase) = Unit
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    @Test
    fun `an older app over a newer database keeps the data`() {
        val first = current()
        first.writableDatabase.insert("blocked_local", null, values("address_key" to "k", "address" to "K", "created_at" to 1L))
        // A later release wrote the file; this build is older than it.
        first.writableDatabase.version = DataDatabase.VERSION + 3
        first.close()
        opened.clear()

        val db = current().writableDatabase
        assertEquals(DataDatabase.VERSION, db.version)
        assertEquals(listOf("K"), db.strings("blocked_local", "address"))
    }
}
