package com.essage.app.conversation

import com.essage.app.inbox.InboxClassifier
import com.essage.app.util.TimeFormat
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.SpamOptions
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** Smart reply eligibility, summary input, schedule defaults and labels. */
class ConversationLogicTest {
    private val zone = ZoneOffset.UTC

    private fun message(direction: Direction, body: String, date: Long = 1L) = Message(
        id = date,
        threadId = 1L,
        address = "+15550100",
        body = body,
        dateMillis = date,
        direction = direction,
        status = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
        read = true,
        isMms = false,
        subscriptionId = -1,
    )

    private val oneToOne = ConversationHeader(
        title = "Ana",
        subtitle = "+15550100",
        addresses = listOf("+15550100"),
        recipients = listOf(Recipient("+15550100", "Ana", null)),
    )
    private val group = oneToOne.copy(addresses = listOf("+15550100", "+15550101"))

    @Test
    fun hideEachMessageSplitsOffIncomingTextsWithListedWords() {
        val stranger = oneToOne.copy(recipients = listOf(Recipient("+15550100", null, null)))
        val list = listOf(
            message(Direction.Incoming, "Claim your gift card", 1),
            message(Direction.Outgoing, "my gift card arrived", 2),
            message(Direction.Incoming, "see you at 8", 3),
            message(Direction.Incoming, "GIFT   CARD winner!", 4),
        )
        val off = SpamFilter(words = listOf("gift card"))
        assertTrue(ConversationViewModel.HiddenSplit.of(list, stranger, off).visible === list)

        val on = off.withOptions(SpamOptions(hideEachMessage = true))
        val split = ConversationViewModel.HiddenSplit.of(list, stranger, on)
        assertEquals(listOf(2L, 3L), split.visible.map { it.id })
        assertEquals(2, split.hiddenCount)
        assertTrue(split.all === list)

        // A saved contact's texts stay, unless contacts are checked too.
        assertEquals(0, ConversationViewModel.HiddenSplit.of(list, oneToOne, on).hiddenCount)
        val contacts = on.withOptions(SpamOptions(hideEachMessage = true, checkContacts = true))
        assertEquals(2, ConversationViewModel.HiddenSplit.of(list, oneToOne, contacts).hiddenCount)
    }

    @Test
    fun findsTheAdWhoseSenderCanBeToldToStop() {
        val line = "+98300012345"
        val bulk = oneToOne.copy(addresses = listOf(line), recipients = listOf(Recipient(line, null, null)))
        fun text(direction: Direction, body: String, date: Long) = message(direction, body, date).copy(address = line)
        val ad = text(Direction.Incoming, "حراج پاییزه فروشگاه نمونه تا ۵۰٪ تخفیف لغو11", 1)
        val later = text(Direction.Incoming, "ساعت کار فروشگاه نمونه تغییر کرد", 2)
        fun found(header: ConversationHeader, vararg messages: Message) = ConversationViewModel.stoppableAd(messages.toList(), header)?.id

        assertEquals(1L, found(bulk, ad, later))
        assertEquals("the newest ad", 3L, found(bulk, ad, later, ad.copy(id = 3)))
        assertEquals("no ad", null, found(bulk, later))
        assertEquals("a contact", null, found(bulk.copy(recipients = listOf(Recipient(line, "نمونه", null))), ad))
        assertEquals("a group", null, found(bulk.copy(addresses = listOf(line, "+98300012346")), ad))

        val stop = text(Direction.Outgoing, "11", 3)
        assertEquals("already asked", null, found(bulk, ad, later, stop))
        assertEquals("that text failed", 1L, found(bulk, ad, later, stop.copy(status = MessageStatus.Failed)))
        assertEquals("the ads went on", 4L, found(bulk, ad, stop, ad.copy(id = 4)))
    }

    @Test
    fun askingAnAdvertiserToStopIsNotWritingToIt() {
        fun wrote(body: String) = InboxClassifier.sampleOf(listOf(message(Direction.Outgoing, body))).hasOutgoing
        assertEquals(false, wrote("11"))
        assertEquals(false, wrote("۱۱"))
        assertEquals(true, wrote("11 لطفا"))
    }

    @Test
    fun theAdFilterHidesAdsOnlyInThreadsTheUserNeverWroteIn() {
        val stranger = oneToOne.copy(recipients = listOf(Recipient("+15550100", null, null)))
        val ad = "🔥فقط امروز ۷۰٪ تخفیف روی همه کالاها🔥 حراج بزرگ پایان فصل، خرید اقساطی بدون ضامن با کد PAY70 👇 shop.ir/off لغو11"
        val list = listOf(
            message(Direction.Incoming, ad, 1),
            message(Direction.Incoming, "see you at 8", 2),
        )
        val all = SpamFilter(options = SpamOptions(ads = AdsFilter.All))
        assertEquals(listOf(2L), ConversationViewModel.HiddenSplit.of(list, stranger, all).visible.map { it.id })
        assertEquals(0, ConversationViewModel.HiddenSplit.of(list, stranger, SpamFilter()).hiddenCount)

        val answered = list + message(Direction.Outgoing, "thanks", 3)
        assertEquals(0, ConversationViewModel.HiddenSplit.of(answered, stranger, all).hiddenCount)
        assertEquals(0, ConversationViewModel.HiddenSplit.of(list, oneToOne, all).hiddenCount)
        // The user wrote earlier than the loaded messages reach, or that isn't known yet: nothing hidden.
        assertEquals(0, ConversationViewModel.HiddenSplit.of(list, stranger, all, wrote = true).hiddenCount)
        assertEquals(0, ConversationViewModel.HiddenSplit.of(list, stranger, all, wrote = null).hiddenCount)
    }

    @Test
    fun repliesOnlyToTheLatestIncomingTextOfAOneToOneThread() {
        val incoming = listOf(message(Direction.Outgoing, "hey", 1), message(Direction.Incoming, "Are you free?", 2))
        val input = ConversationViewModel.replyInput(incoming, oneToOne)!!
        assertEquals("Are you free?", input.body)
        assertTrue(input.senderIsContact)
        assertTrue(input.isIncoming)

        assertNull(ConversationViewModel.replyInput(incoming, group))
        assertNull(ConversationViewModel.replyInput(incoming.reversed(), oneToOne))
        assertNull(ConversationViewModel.replyInput(listOf(message(Direction.Incoming, " ")), oneToOne))
        assertNull(ConversationViewModel.replyInput(emptyList(), oneToOne))
    }

    @Test
    fun summarySkipsMediaOnlyMessages() {
        val inputs = ConversationViewModel.summaryInputs(
            listOf(message(Direction.Incoming, "a", 1), message(Direction.Outgoing, "", 2), message(Direction.Outgoing, "b", 3)),
        )
        assertEquals(listOf("a", "b"), inputs.map { it.body })
        assertEquals(listOf(true, false), inputs.map { it.isIncoming })
    }

    @Test
    fun dayFirstLocales() {
        assertFalse(ConversationViewModel.dayFirst(Locale.US))
        assertTrue(ConversationViewModel.dayFirst(Locale.UK))
        assertTrue(ConversationViewModel.dayFirst(Locale.forLanguageTag("fa-IR")))
    }

    @Test
    fun scheduleDefaults() {
        val now = LocalDateTime.of(2026, 10, 11, 15, 42)
        assertEquals(LocalDateTime.of(2026, 10, 11, 17, 0), ScheduleDefaults.suggested(now))
        val existing = LocalDateTime.of(2026, 10, 20, 8, 15).toInstant(zone).toEpochMilli()
        assertEquals(LocalDateTime.of(2026, 10, 20, 8, 15), ScheduleDefaults.initial(existing, now, zone))
        assertEquals(LocalDateTime.of(2026, 10, 11, 17, 0), ScheduleDefaults.initial(null, now, zone))
        val past = LocalDateTime.of(2026, 10, 9, 8, 15).toInstant(zone).toEpochMilli()
        assertEquals(LocalDateTime.of(2026, 10, 11, 17, 0), ScheduleDefaults.initial(past, now, zone))
    }

    @Test
    fun scheduleLabels() {
        val now = LocalDateTime.of(2026, 10, 11, 15, 30).toInstant(zone).toEpochMilli()
        fun at(m: Int, d: Int, h: Int, y: Int = 2026) = LocalDateTime.of(y, m, d, h, 0).toInstant(zone).toEpochMilli()
        assertEquals("Today 17:00", TimeFormat.scheduleLabel(at(10, 11, 17), now, zone, Locale.US))
        assertEquals("Tomorrow 09:00", TimeFormat.scheduleLabel(at(10, 12, 9), now, zone, Locale.US))
        assertEquals("Wed 14 Oct 09:00", TimeFormat.scheduleLabel(at(10, 14, 9), now, zone, Locale.US))
        assertEquals("2 Jan 2027 09:00", TimeFormat.scheduleLabel(at(1, 2, 9, 2027), now, zone, Locale.US))
    }
}
