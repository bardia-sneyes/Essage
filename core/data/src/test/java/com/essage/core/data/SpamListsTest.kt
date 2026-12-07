package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamOptions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The spam tables in the real SQLite schema (Robolectric), including the v1 -> v2 migration. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpamListsTest {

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

    private fun database() = DataDatabase(context).also { opened += it }

    private fun lists(db: DataDatabase = database(), clock: () -> Long = System::currentTimeMillis) = SqlSpamLists(db, clock = clock)

    /** The schema exactly as version 1 shipped it. */
    private class V1(context: Context) : SQLiteOpenHelper(context, DataDatabase.NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE conversation_prefs (_id INTEGER PRIMARY KEY AUTOINCREMENT, thread_id INTEGER NOT NULL, " +
                    "participant_key TEXT NOT NULL, pinned_at INTEGER, archived_at INTEGER, muted_until INTEGER, orphaned_at INTEGER)",
            )
            db.execSQL("CREATE TABLE blocked_local (address_key TEXT PRIMARY KEY NOT NULL, address TEXT NOT NULL, created_at INTEGER NOT NULL)")
            db.execSQL(
                "CREATE TABLE scheduled_messages (_id INTEGER PRIMARY KEY AUTOINCREMENT, addresses TEXT NOT NULL, body TEXT NOT NULL, " +
                    "attachments TEXT NOT NULL, send_at INTEGER NOT NULL, sub_id INTEGER NOT NULL, state INTEGER NOT NULL, " +
                    "created_at INTEGER NOT NULL, error TEXT)",
            )
            db.execSQL("CREATE INDEX scheduled_due ON scheduled_messages (state, send_at)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    @Test
    fun migrationFromVersion1AddsEmptySpamTablesAndKeepsData() {
        V1(context).use { v1 ->
            v1.writableDatabase.insert(
                "blocked_local",
                null,
                ContentValues().apply {
                    put("address_key", "spam-co")
                    put("address", "SPAM-CO")
                    put("created_at", 1L)
                },
            )
            v1.writableDatabase.insert(
                "conversation_prefs",
                null,
                ContentValues().apply {
                    put("thread_id", 7L)
                    put("participant_key", "5550100199")
                    put("pinned_at", 10L)
                },
            )
        }

        val db = database()
        assertEquals(DataDatabase.VERSION, db.readableDatabase.version)
        for (table in listOf("otp_sender_rules", "message_drafts", "starred_messages")) {
            db.readableDatabase.query(table, null, null, null, null, null, null).use { c -> assertEquals(0, c.count) }
        }
        db.readableDatabase.query("blocked_local", arrayOf("address"), null, null, null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("SPAM-CO", c.getString(0))
        }
        db.readableDatabase.query("conversation_prefs", arrayOf("pinned_at"), null, null, null, null, null).use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(10L, c.getLong(0))
        }
        val state = lists(db).current()
        assertTrue(state.words.isEmpty())
        assertTrue(state.senders.isEmpty())
        assertTrue(state.allowed.isEmpty())
    }

    /** Rolls a fresh database back to [version] by dropping the tables later versions added. */
    private fun downgradeTo(version: Int) {
        DataDatabase(context).use { fresh ->
            val db = fresh.writableDatabase
            if (version < 4) {
                db.execSQL("DROP TABLE message_drafts")
                db.execSQL("DROP TABLE starred_messages")
            }
            if (version < 3) db.execSQL("DROP TABLE otp_sender_rules")
            db.version = version
        }
    }

    @Test
    fun migrationFromVersions2And3AddsTheLaterTables() {
        for (version in listOf(2, 3)) {
            context.deleteDatabase(DataDatabase.NAME)
            downgradeTo(version)
            DataDatabase(context).use { db ->
                assertEquals(DataDatabase.VERSION, db.readableDatabase.version)
                for (table in listOf("otp_sender_rules", "message_drafts", "starred_messages")) {
                    db.readableDatabase.query(table, null, null, null, null, null, null).use { c -> assertEquals(0, c.count) }
                }
                assertTrue(SqlSpamLists(db, clock = System::currentTimeMillis).current().words.isEmpty())
            }
        }
    }

    @Test
    fun freshInstallHasNoWords() {
        val state = lists().current()
        assertTrue(state.words.isEmpty())
        assertTrue(state.filter.matchedWords("Congratulations, you have won!").isEmpty())
    }

    @Test
    fun migrationToVersion6DropsTheCuratedDefaultsAndKeepsTheUsersWords() {
        DataDatabase(context).use { fresh ->
            val db = fresh.writableDatabase
            fun word(phrase: String, isDefault: Int) = db.insert(
                "spam_words",
                null,
                ContentValues().apply {
                    put("word_key", phrase)
                    put("phrase", phrase)
                    put("is_default", isDefault)
                    put("created_at", 1L)
                },
            )
            word("you have won", 1)
            word("tax refund", 1)
            word("crypto doubler", 0)
            db.version = 5
        }
        val state = lists().current()
        assertEquals(listOf(SpamWord("crypto doubler")), state.words)
    }

    @Test
    fun wordsAreTrimmedAndSingleSpaced() = runTest {
        val spam = lists()
        assertTrue(spam.addWord("  Crypto \t\u00A0  Doubler \n"))
        assertTrue(spam.addWord("crypto doubler")) // already there: still listed, no duplicate
        assertFalse(spam.addWord(" \u2003 "))
        assertEquals(listOf(SpamWord("Crypto Doubler")), spam.current().words)
        assertTrue(spam.current().filter.matchedWords("a CRYPTO    doubler offer").isNotEmpty())

        spam.removeWord(" crypto  DOUBLER")
        assertTrue(spam.current().words.isEmpty())
    }

    @Test
    fun optionsReachTheFilterAndReEmit() = runTest {
        val spam = lists()
        spam.addWord("free gift")
        assertEquals(SpamOptions(), spam.filter().options)
        val options = SpamOptions(hideEachMessage = true, checkContacts = true)
        spam.setOptions(options)
        assertEquals(options, spam.filter().options)
        assertEquals(options, spam.changes().first().options)
        assertEquals(listOf("free gift"), spam.filter().words)
    }

    @Test
    fun reportSpamAndNotSpamMoveSendersBetweenLists() = runTest {
        val spam = lists()
        assertTrue(spam.reportSpam("+989121234567"))
        assertEquals(listOf(SenderPattern("+989121234567")), spam.current().senders)
        assertTrue(spam.current().filter.judge(com.essage.core.intelligence.MessageInput("hi", "09121234567")).isSpam)

        // Not spam: off the numbers list (any format of the same number), onto the allow list.
        assertTrue(spam.markNotSpam("09121234567"))
        assertTrue(spam.current().senders.isEmpty())
        assertEquals(listOf(SenderPattern("09121234567")), spam.current().allowed)

        // Report again: back to the numbers list, off the allow list.
        spam.reportSpam("+98 912 123 4567")
        assertTrue(spam.current().allowed.isEmpty())
        assertEquals(1, spam.current().senders.size)
    }

    @Test
    fun prefixesAreKeptApartFromExactEntries() = runTest {
        val spam = lists()
        spam.addSender(SenderPattern("+98990", isPrefix = true))
        spam.addAllowed(SenderPattern("+989901234567"))
        // An allowed number does not remove the prefix it falls under; the allow list wins anyway.
        assertEquals(listOf(SenderPattern("+98990", isPrefix = true)), spam.current().senders)
        val filter = spam.current().filter
        assertFalse(filter.judge(com.essage.core.intelligence.MessageInput("hi", "+989901234567")).isSpam)
        assertTrue(filter.judge(com.essage.core.intelligence.MessageInput("hi", "+989907654321")).isSpam)

        spam.addAllowed(SenderPattern("BANK", isPrefix = true))
        assertTrue(SenderPattern("BANK", isPrefix = true) in lists(database()).current().allowed)
        spam.removeSender(SenderPattern("+98990", isPrefix = true))
        assertTrue(spam.current().senders.isEmpty())
    }

    @Test
    fun changesEmitAfterEveryEdit() = runTest {
        val spam = lists()
        val before = spam.changes().first()
        spam.addWord("fresh phrase")
        val after = spam.changes().first()
        assertFalse(before === after)
        assertTrue(after.filter.matchedWords("a fresh phrase here").isNotEmpty())
    }

    @Test
    fun backupRoundTripRestoresListsIntoAnotherInstall() = runTest {
        val source = lists()
        source.addWord("crypto doubler")
        source.addSender(SenderPattern("+98990", isPrefix = true))
        source.reportSpam("SPAM-CO")
        source.markNotSpam("+15551234567")
        val backup = source.backup()

        // A different phone: fresh database with its own user word.
        opened.forEach { it.close() }
        opened.clear()
        context.deleteDatabase(DataDatabase.NAME)
        val target = lists()
        target.addWord("local only")
        val changed = target.restore(backup)
        assertTrue(changed > 0)

        val state = target.current()
        val phrases = state.words.map { it.phrase }
        assertTrue("crypto doubler" in phrases)
        assertTrue("local only" in phrases)
        assertEquals(source.current().senders.toSet(), state.senders.toSet())
        assertEquals(listOf(SenderPattern("+15551234567")), state.allowed)

        // Restoring twice changes nothing.
        assertEquals(0, target.restore(backup))
    }
}
