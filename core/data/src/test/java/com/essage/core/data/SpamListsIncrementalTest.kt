package com.essage.core.data

import android.content.Context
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

/** The state [SqlSpamLists] keeps in memory after each write equals what the tables hold. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SpamListsIncrementalTest {

    private lateinit var context: Context
    private lateinit var db: DataDatabase

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
        db = DataDatabase(context)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DataDatabase.NAME)
    }

    /** What a freshly opened instance reads from the tables. */
    private fun fromDisk() = SqlSpamLists(db).current().copy(options = SpamOptions())

    private fun SqlSpamLists.shown() = current().copy(options = SpamOptions())

    @Test
    fun `state after every kind of write matches a fresh read`() = runTest {
        var now = 100L
        val lists = SqlSpamLists(db) { now }
        lists.current()

        assertTrue(lists.addWord("  Free   Prize "))
        assertEquals(fromDisk(), lists.shown())
        // Same timestamp: ties are ordered by name, as the tables are read.
        assertTrue(lists.addWord("alpha"))
        assertTrue(lists.addWord("beta"))
        assertEquals(fromDisk(), lists.shown())
        now = 200L
        assertTrue(lists.addWord("zeta"))
        assertEquals(listOf("zeta", "Free Prize", "alpha", "beta"), lists.current().words.map { it.phrase })
        assertEquals(fromDisk(), lists.shown())

        assertFalse(lists.addWord("   "))
        lists.removeWord("ALPHA")
        assertEquals(fromDisk(), lists.shown())
        assertFalse(lists.current().words.any { it.phrase == "alpha" })

        assertTrue(lists.addSender(SenderPattern("BANK-ALERT")))
        assertTrue(lists.addSender(SenderPattern("+1555", true)))
        assertTrue(lists.addAllowed(SenderPattern("+15550100199")))
        assertTrue(lists.addAllowed(SenderPattern("PROMO", true)))
        assertEquals(fromDisk(), lists.shown())

        // An exact entry takes the matching one off the other list.
        assertTrue(lists.addSender(SenderPattern("+15550100199")))
        assertTrue(lists.current().allowed.none { it.value == "+15550100199" && !it.isPrefix })
        assertTrue(lists.addAllowed(SenderPattern("BANK-ALERT")))
        assertTrue(lists.current().senders.none { it.value == "BANK-ALERT" })
        assertEquals(fromDisk(), lists.shown())

        lists.removeSender(SenderPattern("+1555", true))
        lists.removeAllowed(SenderPattern("PROMO", true))
        assertEquals(fromDisk(), lists.shown())
    }

    @Test
    fun `restore merges and counts only new entries`() = runTest {
        val lists = SqlSpamLists(db) { 5L }
        lists.addWord("keep")
        val backup = BackupSpam(
            words = listOf("keep", "new word"),
            senders = listOf(SpamSenderRecord("SCAM", false), SpamSenderRecord("+44", true)),
            allowed = listOf(SpamSenderRecord("FRIEND", false)),
        )
        assertEquals(4, lists.restore(backup))
        assertEquals(0, lists.restore(backup))
        assertEquals(fromDisk(), lists.shown())
        assertEquals(backup.words.toSet(), lists.backup().words.toSet())
    }

    @Test
    fun `changes emits the latest state and options survive writes`() = runTest {
        val lists = SqlSpamLists(db) { 1L }
        val options = SpamOptions(hideEachMessage = true)
        lists.setOptions(options)
        lists.addWord("hello")
        val seen = lists.changes().first()
        assertEquals(listOf("hello"), seen.words.map { it.phrase })
        assertEquals(options, seen.options)
        assertEquals(options, lists.current().options)
    }

    @Test
    fun `a failed write leaves the memory and the tables alone`() = runTest {
        val lists = SqlSpamLists(db) { 1L }
        lists.addWord("one")
        db.writableDatabase.execSQL("DROP TABLE spam_senders")
        try {
            lists.addSender(SenderPattern("X1"))
            org.junit.Assert.fail("expected the write to fail")
        } catch (expected: android.database.sqlite.SQLiteException) {
            // The table is gone; nothing may have been recorded.
        }
        assertEquals(listOf("one"), lists.current().words.map { it.phrase })
        assertTrue(lists.current().senders.isEmpty())
    }
}
