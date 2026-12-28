package com.essage.app.conversation

import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ExtractionType
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class ConversationEntriesTest {
    private val zone = ZoneOffset.UTC
    private val detector: (String, String?) -> OtpMatch? = { body, _ ->
        Regex("\\d{6}").find(body)?.let { OtpMatch(it.value, 0.9f, it.range.first, it.range.last + 1) }
    }

    private fun at(d: Int, h: Int, m: Int) = LocalDateTime.of(2026, 10, d, h, m).toInstant(zone).toEpochMilli()

    private fun message(
        id: Long,
        millis: Long,
        direction: Direction,
        body: String = "hi",
        status: MessageStatus = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
        address: String = "+15550100",
    ) = Message(
        id = id,
        threadId = 1L,
        address = address,
        body = body,
        dateMillis = millis,
        direction = direction,
        status = status,
        read = true,
        isMms = false,
        subscriptionId = -1,
    )

    private fun build(vararg messages: Message) = ConversationEntries.build(messages.toList(), detector, 0.6f, zone)

    @Test
    fun daySeparatorBeforeEachNewDay() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Incoming),
            message(2, at(10, 9, 1), Direction.Outgoing),
            message(3, at(11, 8, 0), Direction.Incoming),
        )
        val kinds = entries.map { if (it is ConversationEntry.Day) "D" else "M" }
        assertEquals(listOf("D", "M", "M", "D", "M"), kinds)
    }

    @Test
    fun metaOnlyAtEndOfRun() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Outgoing),
            message(2, at(10, 9, 2), Direction.Outgoing),
            message(3, at(10, 9, 30), Direction.Outgoing),
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertFalse(entries[0].showMeta)
        assertTrue(entries[1].showMeta) // 28 minute gap ends the run
        assertTrue(entries[2].showMeta)
    }

    @Test
    fun failedAlwaysShowsMeta() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Outgoing, status = MessageStatus.Failed),
            message(2, at(10, 9, 1), Direction.Outgoing),
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertTrue(entries[0].showMeta)
    }

    @Test
    fun codesOnlyOnIncoming() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Incoming, body = "Code 482913"),
            message(2, at(10, 9, 1), Direction.Outgoing, body = "Sent you 123456"),
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertEquals("482913", entries[0].code?.code)
        assertNull(entries[1].code)
    }

    @Test
    fun keysAreUnique() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Incoming),
            message(2, at(11, 9, 0), Direction.Incoming),
        )
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
    }

    private val names = mapOf("+15550100" to "Ana", "+15550101" to "Bo")

    private fun buildGroup(vararg messages: Message) =
        ConversationEntries.build(messages.toList(), detector, 0.6f, zone, senderLabel = { names[it] ?: it })
            .filterIsInstance<ConversationEntry.Bubble>()

    @Test
    fun groupNamesSenderAtStartOfEachRun() {
        val entries = buildGroup(
            message(1, at(10, 9, 0), Direction.Incoming, address = "+15550100"),
            message(2, at(10, 9, 1), Direction.Incoming, address = "+15550100"),
            message(3, at(10, 9, 2), Direction.Incoming, address = "+15550101"),
            message(4, at(10, 9, 3), Direction.Outgoing),
            message(5, at(10, 9, 4), Direction.Incoming, address = "+15550101"),
        )
        assertEquals(listOf("Ana", null, "Bo", null, "Bo"), entries.map { it.sender })
    }

    @Test
    fun groupRunEndsWhenSenderChanges() {
        val entries = buildGroup(
            message(1, at(10, 9, 0), Direction.Incoming, address = "+15550100"),
            message(2, at(10, 9, 1), Direction.Incoming, address = "+15550101"),
        )
        assertTrue(entries[0].showMeta)
        assertTrue(entries[1].showMeta)
    }

    @Test
    fun groupTreatsReformattedNumberAsSameSender() {
        val entries = buildGroup(
            message(1, at(10, 9, 0), Direction.Incoming, address = "+15550100"),
            message(2, at(10, 9, 1), Direction.Incoming, address = "+1 (555) 0100"),
        )
        assertEquals(listOf("Ana", null), entries.map { it.sender })
        assertFalse(entries[0].showMeta)
    }

    @Test
    fun groupNamesSenderAgainAfterDayChange() {
        val entries = buildGroup(
            message(1, at(10, 9, 0), Direction.Incoming, address = "+15550100"),
            message(2, at(11, 9, 0), Direction.Incoming, address = "+15550100"),
        )
        assertEquals(listOf("Ana", "Ana"), entries.map { it.sender })
    }

    @Test
    fun oneToOneHasNoSenderNames() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Incoming),
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertNull(entries[0].sender)
    }

    /** A payment's label is there also when nothing else in the bank's text is. */
    @Test
    fun aTextWithNothingFoundCanStillHaveAChip() {
        val chip = ChipAction.Movement("Home", "k")
        val entries = ConversationEntries.build(
            messages = listOf(message(1, at(10, 9, 0), Direction.Incoming, body = "x"), message(2, at(10, 9, 1), Direction.Outgoing, body = "y")),
            detect = detector,
            threshold = 0.6f,
            zone = zone,
            extract = { emptyList() },
            chips = { _, _ -> listOf(chip) },
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertEquals(listOf(listOf(chip), emptyList()), entries.map { it.chips })
    }

    @Test
    fun extractionsAndChipsOnlyOnIncomingText() {
        val asked = ArrayList<Long>()
        val entries = ConversationEntries.build(
            messages = listOf(
                message(1, at(10, 9, 0), Direction.Incoming, body = "Pay $5"),
                message(2, at(10, 9, 1), Direction.Outgoing, body = "Pay $6"),
            ),
            detect = detector,
            threshold = 0.6f,
            zone = zone,
            extract = { m ->
                asked += m.id
                listOf(Extraction(ExtractionType.Amount, "$5", "5", 4, 6))
            },
            chips = { _, found -> found.map { ChipAction.Copy("Copy ${it.text}", it.text) } },
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertEquals(listOf(1L), asked)
        assertEquals(listOf(ChipAction.Copy("Copy $5", "$5")), entries[0].chips)
        assertEquals(1, entries[0].extractions.size)
        assertTrue(entries[1].chips.isEmpty())
    }

    @Test
    fun reactionTextsFoldOntoTheirBubbleAndLeaveTheList() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Outgoing, body = "see you at 8"),
            message(2, at(10, 9, 1), Direction.Incoming, body = "Liked \u201csee you at 8\u201d"),
            message(3, at(10, 9, 2), Direction.Incoming, body = "Loved \u201cnobody said this\u201d"),
        )
        val bubbles = entries.filterIsInstance<ConversationEntry.Bubble>()
        assertEquals(listOf(1L, 3L), bubbles.map { it.message.id })
        assertEquals(listOf("\uD83D\uDC4D"), bubbles[0].reactions.map { it.emoji })
        assertTrue(bubbles[1].reactions.isEmpty())
    }

    @Test
    fun runsAreComputedWithoutTheHiddenReactionTexts() {
        val entries = build(
            message(1, at(10, 9, 0), Direction.Outgoing, body = "hello"),
            message(2, at(10, 9, 1), Direction.Incoming, body = "Liked \u201chello\u201d"),
            message(3, at(10, 9, 2), Direction.Outgoing, body = "more"),
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertFalse(entries[0].endsRun)
        assertTrue(entries[1].endsRun)
    }

    @Test
    fun oneToOneRunsIgnoreTheAddressInBothDirections() {
        // One thread whose messages carry other addresses (a number change, a gateway): one run, with the same ends either way.
        val bubbles = build(
            message(1, at(10, 9, 0), Direction.Incoming, address = "+15550100"),
            message(2, at(10, 9, 1), Direction.Incoming, address = "+15550199"),
            message(3, at(10, 9, 2), Direction.Incoming, address = "+15550100"),
        ).filterIsInstance<ConversationEntry.Bubble>()
        assertEquals(listOf(true, false, false), bubbles.map { it.startsRun })
        assertEquals(listOf(false, false, true), bubbles.map { it.endsRun })
    }

    @Test
    fun detectCacheRunsTheDetectorOncePerMessageBody() {
        var calls = 0
        val counting: (String, String?) -> OtpMatch? = { body, sender -> calls++; detector(body, sender) }
        val cache = DetectCache(maxSize = 10)
        val scope = Any()
        val messages = listOf(
            message(1, at(10, 9, 0), Direction.Incoming, body = "code 482913"),
            message(2, at(10, 9, 1), Direction.Incoming, body = "no code here"),
        )
        fun run(list: List<Message>) = ConversationEntries.build(
            list, counting, 0.6f, zone, detectCache = cache, detectScope = scope,
        ).filterIsInstance<ConversationEntry.Bubble>()

        assertEquals(listOf("482913", null), run(messages).map { it.code?.code })
        assertEquals(2, calls)
        // A new message arrives: the two known ones come from the cache.
        val more = messages + message(3, at(10, 9, 2), Direction.Incoming, body = "again 111222")
        assertEquals(listOf("482913", null, "111222"), run(more).map { it.code?.code })
        assertEquals(3, calls)
        // An edited body is looked at again; so is another sender rule (scope).
        run(listOf(messages[0].copy(body = "code 999000")))
        assertEquals(4, calls)
        ConversationEntries.build(more, counting, 0.6f, zone, detectCache = cache, detectScope = Any())
        assertEquals(7, calls)
        // Outgoing messages are never looked at.
        run(listOf(message(9, at(10, 9, 3), Direction.Outgoing, body = "code 123456")))
        assertEquals(7, calls)
    }

    @Test
    fun detectCacheIsBounded() {
        val cache = DetectCache(maxSize = 3)
        val scope = Any()
        repeat(10) { cache.get(scope, "sms-$it", "body $it", "a") { null } }
        assertEquals(3, cache.size)
    }

    @Test
    fun quotesFindTheirTargetAmongManyMessages() {
        val list = buildList {
            add(message(1, at(10, 9, 0), Direction.Outgoing, body = "Dinner at Sara's tomorrow at seven"))
            repeat(100) { add(message(2L + it, at(10, 9, 1), Direction.Incoming, body = "filler $it")) }
            add(message(200, at(10, 9, 2), Direction.Incoming, body = "> dinner at  sara's tomorrow…\nSounds good"))
            add(message(201, at(10, 9, 3), Direction.Incoming, body = "> x\nreply to nothing"))
        }
        val bubbles = ConversationEntries.build(list, detector, 0.6f, zone, you = "Me").filterIsInstance<ConversationEntry.Bubble>()
        val quote = bubbles[101].quote!!
        assertEquals("sms-1", quote.targetKey)
        assertEquals("Me", quote.author)
        assertNull(bubbles[102].quote!!.targetKey)
    }
}
