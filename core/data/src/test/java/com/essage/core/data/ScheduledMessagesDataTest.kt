package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import com.essage.core.telephony.OutgoingAttachment
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** [AlarmScheduledMessages] over the real schema: validation on update and rows that cannot be decoded. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ScheduledMessagesDataTest {

    private lateinit var context: Context
    private lateinit var db: DataDatabase
    private val now = 1_000_000L
    private val later = now + 3_600_000L

    private lateinit var scheduled: AlarmScheduledMessages

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
        db = DataDatabase(context)
        scheduled = AlarmScheduledMessages(context, db, { error("nothing is sent in these tests") }, { now })
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DataDatabase.NAME)
    }

    private fun insertRow(addresses: String, attachments: String, sendAt: Long = later): Long = db.writableDatabase.insertOrThrow(
        "scheduled_messages",
        null,
        ContentValues().apply {
            put("addresses", addresses)
            put("body", "raw")
            put("attachments", attachments)
            put("send_at", sendAt)
            put("sub_id", -1)
            put("state", ScheduledState.Pending.ordinal)
            put("created_at", now)
        },
    )

    @Test
    fun `update rejects blank text and leaves the message as it was`() = runTest {
        val message = scheduled.schedule(listOf("+15550100199"), "hello", later)
        try {
            scheduled.update(message.id, text = "   ")
            fail("expected a blank text to be refused")
        } catch (expected: IllegalArgumentException) {
            // Refused.
        }
        assertEquals("hello", scheduled.all().first().single().text)
        assertEquals("changed", scheduled.update(message.id, text = "changed")?.text)
        assertEquals(later + 1, scheduled.update(message.id, sendAtMillis = later + 1)?.sendAtMillis)
    }

    /** One scheduled with a picture, and the app's own copy of it. */
    private suspend fun withPicture(): Pair<ScheduledMessage, File> {
        val source = File(context.cacheDir, "picture").apply { writeText("made up") }
        val message = scheduled.schedule(listOf("+15550100199"), "look", later, listOf(OutgoingAttachment(Uri.fromFile(source), "image/png", "a.png")))
        return message to File(checkNotNull(Uri.parse(message.attachments.single().uri).path))
    }

    @Test
    fun `a withdrawn message is off the queue and comes back whole`() = runTest {
        val (message, copy) = withPicture()
        assertEquals(message, scheduled.withdraw(message.id))
        assertEquals(emptyList<ScheduledMessage>(), scheduled.all().first())
        scheduled.rearm()
        assertTrue(copy.exists())

        scheduled.putBack(message)
        assertEquals(listOf(message), scheduled.all().first())
        assertEquals("made up", copy.readText())
        // Too late to discard: it is in use again.
        scheduled.discard(message)
        assertTrue(copy.exists())
    }

    @Test
    fun `discarding a withdrawn message deletes its attachments, as cancel does`() = runTest {
        val (message, copy) = withPicture()
        scheduled.discard(checkNotNull(scheduled.withdraw(message.id)))
        assertFalse(copy.exists())

        val (other, otherCopy) = withPicture()
        assertTrue(scheduled.cancel(other.id))
        assertFalse(otherCopy.exists())
        assertFalse(scheduled.cancel(other.id))
        assertNull(scheduled.withdraw(other.id))
    }

    @Test
    fun `attachments left by a killed app are cleaned up, those in use are not`() = runTest {
        val (kept, keptCopy) = withPicture()
        val (gone, goneCopy) = withPicture()
        scheduled.withdraw(gone.id)
        // A new process: nothing can put the withdrawn one back any more.
        AlarmScheduledMessages(context, db, { error("nothing is sent in these tests") }, { now }).rearm()
        assertTrue(keptCopy.exists())
        assertFalse(goneCopy.exists())
        assertEquals(listOf(kept.id), scheduled.all().first().map { it.id })
    }

    @Test
    fun `update of a message that is gone is still null for blank text`() = runTest {
        assertNull(scheduled.update(12345L, text = ""))
    }

    @Test
    fun `a row that cannot be decoded does not hide the others`() = runTest {
        val good = scheduled.schedule(listOf("+15550100199"), "fine", later)
        insertRow(addresses = "not json", attachments = "[]")
        insertRow(addresses = "[\"+15550100777\"]", attachments = "[{\"uri\": 5}]")

        val list = scheduled.all().first()
        assertEquals(listOf(good.id), list.map { it.id })
        scheduled.rearm()
        assertNotNull(scheduled.forAddresses(listOf("+1 555 010 0199")).first().singleOrNull())
        assertEquals("fine", scheduled.update(good.id, text = "fine")?.text)
    }
}
