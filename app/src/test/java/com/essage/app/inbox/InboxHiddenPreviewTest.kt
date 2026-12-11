package com.essage.app.inbox

import android.app.Application
import com.essage.core.data.ConversationItem
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.SpamOptions
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.Recipient
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A thread whose latest text "Hide each message" hides shows, and sorts by, its last visible message. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class InboxHiddenPreviewTest {
    private val filter = SpamFilter(words = listOf("gift card"), options = SpamOptions(hideEachMessage = true))
    private val note = "Hidden by spam filters"

    private fun conversation(id: Long, snippet: String, date: Long, name: String? = null) =
        Conversation(id, listOf(Recipient("+1555010$id", name, null)), snippet, date, unreadCount = 0)

    private fun message(body: String, date: Long, direction: Direction = Direction.Incoming, address: String = "+15550101") = Message(
        id = date,
        threadId = 1,
        address = address,
        body = body,
        dateMillis = date,
        direction = direction,
        status = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
        read = true,
        isMms = false,
        subscriptionId = -1,
    )

    @Test
    fun thePreviewIsTheNewestTextThatIsNotHidden() {
        val c = conversation(1, "Win a gift card now", 300)
        val newestFirst = listOf(
            message("Win a gift card now", 300),
            message("Another gift card for you", 200),
            message("See you at 6", 100),
        )
        assertEquals(Preview("See you at 6", 100), InboxClassifier.preview(c, newestFirst, filter))
    }

    @Test
    fun ourOwnTextsAndPicturesShow() {
        val c = conversation(1, "Win a gift card now", 300)
        // The user's own words are never hidden, even with a listed word in them.
        val sent = listOf(message("Win a gift card now", 300), message("Did you get a gift card?", 200, Direction.Outgoing))
        assertEquals(Preview("Did you get a gift card?", 200), InboxClassifier.preview(c, sent, filter))
        // A picture without text shows as a blank snippet, which the row labels as an attachment.
        val picture = listOf(message("Win a gift card now", 300), message("", 150))
        assertEquals(Preview("", 150), InboxClassifier.preview(c, picture, filter))
    }

    @Test
    fun noPreviewWhenEveryTextIsHidden() {
        val c = conversation(1, "Win a gift card now", 300)
        assertNull(InboxClassifier.preview(c, listOf(message("Win a gift card now", 300), message("gift card again", 200)), filter))
        assertNull(InboxClassifier.preview(c, emptyList(), filter))
    }

    @Test
    fun aHiddenTextNeitherShowsNorLiftsTheThread() {
        val friend = conversation(1, "Win a gift card now", 300)
        val shop = conversation(2, "Your parcel is out for delivery", 200)
        val judged = mapOf(
            1L to Classification(null, MessageCategory.Personal, hidden = true, preview = Preview("See you at 6", 100)),
            2L to Classification(null, MessageCategory.Delivery),
        )
        // No drafts attached afterwards: the rows themselves must be in order.
        val rows = inboxRows(listOf(ConversationItem(friend, null, false), ConversationItem(shop, null, false)), note, resort = true) {
            judged.getValue(it.threadId)
        }
        assertEquals(listOf(2L, 1L), rows.map { it.threadId })
        val row = rows[1]
        assertEquals("See you at 6", row.conversation.snippet)
        assertEquals(100L, row.conversation.dateMillis)
        assertEquals(100L, row.sortMillis)
        assertEquals(300L, row.latestMillis)
        assertTrue(row.hidden)
    }

    @Test
    fun withoutAPreviewTheNoteShowsInPlace() {
        val c = conversation(1, "Win a gift card now", 300)
        val rows = inboxRows(listOf(ConversationItem(c, null, false)), note, resort = true) {
            Classification(null, MessageCategory.Spam, hidden = true)
        }
        assertEquals(note, rows.single().conversation.snippet)
        assertEquals(300L, rows.single().conversation.dateMillis)
        assertNull(rows.single().latestMillis)
    }

    @Test
    fun underSpamARowShowsTheHiddenTextAndItsTime() {
        val c = conversation(1, "Win a gift card now", 300)
        fun row(preview: Preview?) = inboxRows(listOf(ConversationItem(c, null, false)), note, resort = true) {
            Classification(null, MessageCategory.Spam, hidden = true, preview = preview)
        }.single()
        listOf(row(null), row(Preview("See you at 6", 100))).forEach { held ->
            // Everywhere else the text stays out of the conversation itself.
            assertTrue("gift card" !in held.conversation.snippet)
            val shown = held.revealed()
            assertEquals("Win a gift card now", shown.conversation.snippet)
            assertEquals(300L, shown.sortMillis)
        }
    }

    @Test
    fun revealingARowThatHidesNothingChangesNothing() {
        val c = conversation(1, "Hi", 300)
        val row = inboxRows(listOf(ConversationItem(c, null, false)), note, resort = true) {
            Classification(null, MessageCategory.Spam)
        }.single()
        assertEquals(row, row.revealed())
    }

    @Test
    fun pinnedThreadsKeepTheirOrder() {
        val first = conversation(1, "Win a gift card now", 300)
        val second = conversation(2, "Hi", 200)
        val judged = mapOf(
            1L to Classification(null, MessageCategory.Personal, hidden = true, preview = Preview("Old", 50)),
            2L to Classification(null, MessageCategory.Personal),
        )
        val rows = inboxRows(listOf(ConversationItem(first, null, false), ConversationItem(second, null, false)), note, resort = false) {
            judged.getValue(it.threadId)
        }
        assertEquals(listOf(1L, 2L), rows.map { it.threadId })
    }

    @Test
    fun theSavedInboxKeepsTheRealLatestTime() {
        val item = InboxItem(
            conversation = conversation(1, "See you at 6", 100),
            code = null,
            category = MessageCategory.Personal,
            hidden = true,
            latestMillis = 300,
        )
        val snapshot = InboxSnapshot(File(Files.createTempDirectory("inbox").toFile(), "inbox.json"))
        snapshot.write(InboxLists(pinned = emptyList(), inbox = listOf(item), archived = emptyList()))
        assertEquals(item, snapshot.read()!!.inbox.single())
    }
}
