package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SummarizerTest {

    private val summarizer = ExtractiveSummarizer()
    private val friend = "+14155550123"

    private fun msg(body: String, t: Long, incoming: Boolean = true) =
        MessageInput(body, if (incoming) friend else null, senderIsContact = incoming, isIncoming = incoming, timestampMillis = t)

    private val thread = listOf(
        msg("hey", 1),
        msg("hi!", 2, incoming = false),
        msg("how was the trip", 3),
        msg("great, tired though lol", 4, incoming = false),
        msg("ok", 5),
        msg("Dinner at Sara's place tomorrow at 7pm, can you bring dessert?", 6),
        msg("sure, I'll get a cake", 7, incoming = false),
        msg("👍", 8),
        msg("Also you owe me \$40 for the tickets", 9),
        msg("ok", 10, incoming = false),
    )

    @Test
    fun shortThreadsAreNotSummarised() {
        assertNull(summarizer.summarize(thread.take(3)))
    }

    @Test
    fun picksInformativeMessagesInOrder() {
        val s = summarizer.summarize(thread)!!
        assertTrue(s.text, s.text.contains("Dinner at Sara's place tomorrow at 7pm"))
        assertTrue(s.text, s.text.contains("\$40"))
        assertTrue(s.text, s.text.length <= 200)
        assertTrue("filler never quoted: ${s.text}", !s.text.split(ExtractiveSummarizer.SEPARATOR).any { it == "ok" || it == "👍" })
        assertEquals(s.messageIndices.sorted(), s.messageIndices)
        val types = s.keyFacts.map { it.type }.toSet()
        assertTrue(s.keyFacts.toString(), ExtractionType.DateTime in types && ExtractionType.Amount in types)
    }

    @Test
    fun outgoingQuotesArePrefixed() {
        val s = ExtractiveSummarizer(maxQuotes = 10, maxChars = 1000).summarize(thread)!!
        assertTrue(s.text, s.text.contains("You: sure, I'll get a cake"))
    }

    @Test
    fun respectsMaxCharsAndTruncates() {
        val long = List(8) { i -> msg("Message number $i " + "with a lot of extra words ".repeat(10) + "on 2026-10-1$i", i.toLong()) }
        val s = ExtractiveSummarizer(maxChars = 120).summarize(long)!!
        assertTrue(s.text, s.text.length <= 120)
        assertTrue(s.text, s.text.endsWith("…"))
    }

    @Test
    fun persianThread() {
        val fa = listOf(
            msg("سلام", 1), msg("سلام", 2, false), msg("خوبی؟", 3), msg("مرسی", 4, false), msg("باشه", 5),
            msg("فردا ساعت ۵ عصر جلسه داریم، یادت نره مدارک رو بیاری", 6), msg("اوکی", 7, false),
        )
        val s = summarizer.summarize(fa)!!
        assertTrue(s.text, s.text.contains("فردا ساعت ۵ عصر جلسه"))
        assertEquals("فردا 17:00", s.keyFacts.first { it.type == ExtractionType.DateTime }.value)
    }

    @Test
    fun onlyFillerGivesNull() {
        assertNull(summarizer.summarize(List(8) { msg("ok", it.toLong()) }))
    }
}
