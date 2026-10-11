package com.essage.core.data

import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [DraftBook] rules, and [SqlDrafts] / [SqlStarredMessages] over the real schema (Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DraftsTest {

    private lateinit var context: Context
    private val opened = ArrayList<DataDatabase>()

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

    // DraftBook ---------------------------------------------------------------------------

    @Test
    fun saveReplacesTheThreadsDraftAndPutsItFirst() {
        var list = DraftBook.save(emptyList(), 1, listOf("+15550100199"), "hi", 10)
        list = DraftBook.save(list, 2, listOf("+15550100200"), "other", 20)
        list = DraftBook.save(list, 1, listOf("+15550100199"), "hi there", 30)
        assertEquals(listOf("hi there", "other"), list.map { it.text })
        assertEquals(30L, list.first().updatedAtMillis)
    }

    @Test
    fun blankTextRemovesTheDraft() {
        val list = DraftBook.save(emptyList(), 1, listOf("+15550100199"), "hi", 10)
        assertTrue(DraftBook.save(list, 1, listOf("+15550100199"), "   ", 20).isEmpty())
        assertTrue(DraftBook.clear(list, 1, emptyList()).isEmpty())
    }

    @Test
    fun findMatchesThreadIdThenParticipants() {
        val list = DraftBook.save(emptyList(), 5, listOf("+1 555-010-0199"), "hello", 10)
        assertEquals("hello", DraftBook.find(list, 5, "")?.text)
        // A re-created thread with a new id: matched by who it is with.
        assertEquals("hello", DraftBook.find(list, 9, ParticipantKey.of(listOf("5550100199")))?.text)
        assertNull(DraftBook.find(list, 9, ParticipantKey.of(listOf("+15550100777"))))
    }

    @Test
    fun savingOnANewThreadIdMovesTheDraftThere() {
        var list = DraftBook.save(emptyList(), 5, listOf("+15550100199"), "hello", 10)
        list = DraftBook.save(list, 9, listOf("+15550100199"), "hello again", 20)
        assertEquals(1, list.size)
        assertEquals(9L, list.single().threadId)
    }

    @Test
    fun unchangedTextKeepsItsTime() {
        val list = DraftBook.save(emptyList(), 1, listOf("+15550100199"), "same", 10)
        assertEquals(10L, DraftBook.save(list, 1, listOf("+15550100199"), "same", 99).single().updatedAtMillis)
    }

    @Test
    fun addressesSurviveTheColumnRoundTrip() {
        val addresses = listOf("+15550100199", "BANK-ALERT")
        assertEquals(addresses, DraftBook.splitAddresses(DraftBook.joinAddresses(addresses)))
    }

    // SqlDrafts ---------------------------------------------------------------------------

    @Test
    fun draftsPersistAcrossInstancesAndClear() = runTest {
        var now = 100L
        val drafts = SqlDrafts(database()) { now }
        drafts.save(3, listOf("+15550100199"), "see you at 5")
        now = 200L
        // A number that was never texted: no messages, but the draft is kept for it.
        drafts.save(4, listOf("+15550100300"), "first text")

        val reopened = SqlDrafts(database())
        assertEquals(listOf("first text", "see you at 5"), reopened.current().map { it.text })
        assertEquals("see you at 5", reopened.find(3, emptyList())?.text)
        assertEquals(listOf("+15550100300"), reopened.find(-1, listOf("+1 555 010 0300"))?.addresses)

        reopened.clear(3, listOf("+15550100199"))
        assertNull(reopened.find(3, emptyList()))
        assertEquals(listOf("first text"), reopened.changes().first().map { it.text })
    }

    // SqlStarredMessages ------------------------------------------------------------------

    @Test
    fun starAndUnstar() = runTest {
        val starred = SqlStarredMessages(database()) { 50L }
        val sms = com.essage.core.telephony.Message(
            id = 7, threadId = 2, address = "+15550100199", body = "keep this", dateMillis = 10,
            direction = com.essage.core.telephony.Direction.Incoming,
            status = com.essage.core.telephony.MessageStatus.Received, read = true, isMms = false, subscriptionId = -1,
        )
        starred.star(listOf(sms, sms.copy(isMms = true, body = "")), "Mara")
        val list = starred.changes().first()
        assertEquals(setOf("sms-7", "mms-7"), list.map { it.key }.toSet())
        assertEquals("Mara", list.first().title)
        starred.unstar(listOf("sms-7"))
        assertEquals(listOf("mms-7"), SqlStarredMessages(database()).changes().first().map { it.key })
    }
}
