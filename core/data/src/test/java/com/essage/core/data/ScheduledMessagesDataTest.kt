package com.essage.core.data

import android.content.ContentValues
import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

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
