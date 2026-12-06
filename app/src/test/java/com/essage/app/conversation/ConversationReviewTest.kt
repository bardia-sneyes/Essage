package com.essage.app.conversation

import android.app.Application
import android.net.Uri
import com.essage.core.data.Draft
import com.essage.core.data.Drafts
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.OutgoingAttachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/** The conversation's cache, write queue, shared-file cap and saved composer state. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ConversationReviewTest {

    private fun message(id: Long, body: String = "hi", incoming: Boolean = true) = Message(
        id = id,
        threadId = 1,
        address = "+15550100",
        body = body,
        dateMillis = id * 1000,
        direction = if (incoming) Direction.Incoming else Direction.Outgoing,
        status = MessageStatus.Received,
        read = true,
        isMms = false,
        subscriptionId = -1,
    )

    private fun bubble(m: Message, text: String = m.body) = ConversationEntry.Bubble(m, code = null, showMeta = true, text = text)

    private fun file(name: String) = OutgoingAttachment(Uri.parse("content://shared/$name"), "image/jpeg", name)

    @Test
    fun nextMinuteIsLessThanAMinuteAwayAndAWholeOneOnTheBoundary() {
        assertEquals(60_000L, millisToNextMinute(0L))
        assertEquals(1_000L, millisToNextMinute(59_000L))
        assertEquals(58_500L, millisToNextMinute(61_500L))
        assertEquals(60_000L, millisToNextMinute(1_700_000_040_000L))
    }

    @Test
    fun extractionCacheRunsOncePerMessageBodyAndForgetsWhatLeft() {
        var runs = 0
        val cache = ExtractionCache { runs++; emptyList() }
        val a = message(1, "see https://example.com")
        val b = message(2, "call 555")
        cache.get(a); cache.get(a); cache.get(b)
        assertEquals(2, runs)
        // An edited body is looked at again.
        cache.get(a.copy(body = "see https://example.org"))
        assertEquals(3, runs)
        cache.retain(listOf(bubble(b)))
        assertEquals(1, cache.size)
        cache.get(a)
        assertEquals(4, runs)
        cache.get(b)
        assertEquals(4, runs)
    }

    private class FakeDrafts(private val firstSaveDelay: Long) : Drafts {
        val log: MutableList<String> = Collections.synchronizedList(ArrayList())
        override fun changes(): Flow<List<Draft>> = emptyFlow()
        override fun current(): List<Draft> = emptyList()
        override suspend fun save(threadId: Long, addresses: List<String>, text: String) {
            if (log.isEmpty()) delay(firstSaveDelay)
            log += "save:$text"
        }
        override suspend fun clear(threadId: Long, addresses: List<String>) {
            log += "clear"
        }
    }

    @Test
    fun draftWritesLandInTheOrderTheyWereAskedFor() = runBlocking {
        val store = FakeDrafts(firstSaveDelay = 80)
        val scope = CoroutineScope(Dispatchers.Default)
        val writer = DraftWriter(store, scope)
        // A slow first save must not be overtaken by the clear that follows it.
        writer.save(1, listOf("+1"), "hello")
        writer.clear(1, listOf("+1"))
        writer.save(1, listOf("+1"), "again")
        writer.close()
        withTimeout(5_000) { while (store.log.size < 3) delay(10) }
        assertEquals(listOf("save:hello", "clear", "save:again"), store.log.toList())
    }

    @Test
    fun sharedFilesFitTheCapInOrderAndASmallerLaterOneStillFits() {
        val a = file("a"); val b = file("b"); val c = file("c"); val d = file("d")
        val sizes = mapOf(a to 40L, b to 70L, c to 50L, d to null)
        val kept = SharedAttachmentCap.fit(listOf(a, b, c, d), 100) { sizes[it] }
        assertEquals(listOf(a, c, d), kept)
    }

    @Test
    fun aSizeThatCantBeReadCountsAsNothing() {
        val a = file("a"); val b = file("b")
        val kept = SharedAttachmentCap.fit(listOf(a, b), 10) { if (it == a) throw SecurityException("no") else 5L }
        assertEquals(listOf(a, b), kept)
    }

    @Test
    fun composerStateSurvivesTheRoundTripThroughSavedState() {
        val reply = ReplyTarget("sms-4", "see you at 8", "Ana")
        assertEquals(reply, SavedComposer.decodeReply(SavedComposer.encode(reply)))
        assertNull(SavedComposer.decodeReply(null))
        assertNull(SavedComposer.decodeReply(arrayListOf("only", "two")))
        assertNull(SavedComposer.encode(null as ReplyTarget?))

        val files = listOf(file("a"), OutgoingAttachment(Uri.parse("content://shared/b"), "application/pdf", null))
        assertEquals(files, SavedComposer.decodeAttachments(SavedComposer.encode(files)))
        assertEquals(emptyList<OutgoingAttachment>(), SavedComposer.decodeAttachments(SavedComposer.encode(emptyList())))
    }

    @Test
    fun theLatestMessageToAnswerIsTheNewestBubbleLessItsQuote() {
        val older = message(1, "older")
        val newest = message(2, "> quoted line\nSure, see you")
        val entries = listOf(
            bubble(newest, text = "Sure, see you"),
            bubble(older),
            ConversationEntry.Day(0, 0),
        )
        val latest = ConversationViewModel.latestBubbleMessage(entries).single()
        assertEquals(2L, latest.id)
        assertEquals("Sure, see you", latest.body)
        assertEquals(emptyList<Message>(), ConversationViewModel.latestBubbleMessage(listOf(ConversationEntry.Day(0, 0))))
    }
}
