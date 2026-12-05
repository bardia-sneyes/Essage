package com.essage.app.conversation

import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class QuotesTest {
    @Test
    fun composedReplyParsesBack() {
        val body = Quotes.compose("Are we still on for tonight?", "Yes, 8pm")
        val parsed = Quotes.parse(body)!!
        assertEquals("Are we still on for tonight?", parsed.quote)
        assertEquals("Yes, 8pm", parsed.reply)
        assertEquals(body.indexOf("Yes"), parsed.replyStart)
    }

    @Test
    fun plainTextIsNotAQuote() {
        assertNull(Quotes.parse("> just one line"))
        assertNull(Quotes.parse("hello\n> world"))
        assertNull(Quotes.parse(">no space\nreply"))
        assertNull(Quotes.parse("> quote\n   "))
    }

    @Test
    fun longSnippetIsCutOnAWord() {
        val long = "word ".repeat(40)
        val snippet = Quotes.snippet(long)
        assertTrue(snippet.endsWith("…"))
        assertTrue(snippet.length <= Quotes.MAX_SNIPPET + 1)
        assertFalse(snippet.dropLast(1).endsWith(" "))
    }

    @Test
    fun snippetDoesNotSplitASurrogatePair() {
        val text = "a".repeat(Quotes.MAX_SNIPPET - 1) + "\uD83D\uDE00" + "b".repeat(10)
        val snippet = Quotes.snippet(text)
        assertEquals("a".repeat(Quotes.MAX_SNIPPET - 1) + "…", snippet)
    }

    @Test
    fun snippetOfAReplyLeavesItsOwnQuoteOut() {
        assertEquals("Sure", Quotes.snippet(Quotes.compose("Coffee?", "Sure")))
        assertEquals("one two", Quotes.snippet("one\n  two"))
    }

    @Test
    fun quoteMatchesItsSourceDespiteCutAndCase() {
        val source = "Your parcel arrives tomorrow between 9 and 12, reply STOP to opt out of updates please"
        assertTrue(Quotes.quotes(Quotes.snippet(source), source))
        assertFalse(Quotes.quotes("Something else", source))
    }

    @Test
    fun entriesFoldTheQuoteAndLinkTheTarget() {
        fun message(id: Long, direction: Direction, body: String) = Message(
            id = id, threadId = 1L, address = "+15550100", body = body, dateMillis = id * 60_000L,
            direction = direction,
            status = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
            read = true, isMms = false, subscriptionId = -1,
        )
        val detector: (String, String?) -> OtpMatch? = { _, _ -> null }
        val entries = ConversationEntries.build(
            listOf(
                message(1, Direction.Incoming, "Dinner at Sam's on Friday?"),
                message(2, Direction.Outgoing, Quotes.compose("Dinner at Sam's on Friday?", "Count me in")),
                message(3, Direction.Incoming, Quotes.compose("Something never said", "Huh")),
            ),
            detector, 0.6f, ZoneOffset.UTC,
        ).filterIsInstance<ConversationEntry.Bubble>()
        val reply = entries[1]
        assertEquals("Count me in", reply.text)
        assertEquals("sms-1", reply.quote?.targetKey)
        assertNull(reply.quote?.author)
        assertNull(entries[2].quote?.targetKey)
        assertEquals("Something never said", entries[2].quote?.text)
        assertNull(entries[0].quote)
    }
}
