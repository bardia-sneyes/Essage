package com.essage.core.data

import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.SpamOptions
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hidden spam arriving in an archived thread leaves it archived; anything else brings it back. */
class ArchiveWakeTest {

    private fun message(body: String, direction: Direction = Direction.Incoming, date: Long = 200L) = Message(
        id = date,
        threadId = 1L,
        address = "+15550100",
        body = body,
        dateMillis = date,
        direction = direction,
        status = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
        read = false,
        isMms = false,
        subscriptionId = -1,
    )

    private val hideEach = SpamFilter(words = listOf("gift card"), options = SpamOptions(hideEachMessage = true))
    private val stranger: (String) -> Boolean = { false }

    @Test
    fun onlyHiddenTextsKeepTheThreadArchived() {
        assertFalse(ArchiveWake.wakes(listOf(message("Claim your gift card")), hideEach, stranger, null))
        assertTrue(ArchiveWake.wakes(listOf(message("Claim your gift card"), message("see you at 8")), hideEach, stranger, null))
        // The user's own message, or a picture, always brings it back.
        assertTrue(ArchiveWake.wakes(listOf(message("gift card?", Direction.Outgoing)), hideEach, stranger, null))
        assertTrue(ArchiveWake.wakes(listOf(message("")), hideEach, stranger, null))
        // Without "Hide each message" a listed word still makes the text spam: it stays quiet too.
        assertFalse(ArchiveWake.wakes(listOf(message("Claim your gift card")), SpamFilter(words = listOf("gift card")), stranger, null))
        // A saved contact's text is never spam by a word.
        assertTrue(ArchiveWake.wakes(listOf(message("Claim your gift card")), SpamFilter(words = listOf("gift card")), { true }, null))
    }

    @Test
    fun aListedSenderDoesNotBringTheThreadBack() {
        val listed = SpamFilter(spamSenders = listOf(SenderPattern.parse("+15550100")!!))
        assertFalse(ArchiveWake.wakes(listOf(message("hello")), listed, stranger, null))
        assertTrue(ArchiveWake.wakes(listOf(message("hello")), SpamFilter(), stranger, null))
    }

    @Test
    fun quietThreadsStayArchivedAsOfTheirLatestText() {
        val logic = ConversationPrefsLogic
        val archived = logic.archive(emptyList(), 1, "111", now = 100)
        val threads = listOf(ThreadInfo(1, "111", dateMillis = 200))
        assertEquals(listOf(Waking(1, 100, 200)), logic.waking(archived, threads, now = 300))

        val stays = logic.reconcile(archived, threads, now = 300, quiet = mapOf(1L to 200L))
        assertEquals(200L, stays.single().archivedAtMillis)
        // Judged once: the same texts don't ask again.
        assertTrue(logic.waking(stays, threads, now = 300).isEmpty())

        // A newer text than the quiet one brings it back.
        val back = logic.reconcile(archived, listOf(ThreadInfo(1, "111", dateMillis = 250)), now = 300, quiet = mapOf(1L to 200L))
        assertNull(back.singleOrNull()?.archivedAtMillis)
    }
}
