package com.essage.app.conversation

import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageDetails
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.SimCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.util.Locale

class MessageSelectionTest {

    private fun message(id: Long, body: String, date: Long, mms: Boolean = false, out: Boolean = false, subject: String? = null) = Message(
        id = id,
        threadId = 1,
        address = "+15550100199",
        body = body,
        dateMillis = date,
        direction = if (out) Direction.Outgoing else Direction.Incoming,
        status = if (out) MessageStatus.Delivered else MessageStatus.Received,
        read = true,
        isMms = mms,
        subscriptionId = 2,
        subject = subject,
    )

    @Test
    fun longPressStartsSelectionThenTogglesAndTheLastOneEndsIt() {
        var s = MessageSelection.None
        assertFalse(s.isActive)
        s = s.longPress("sms-1")
        assertTrue(s.isActive)
        s = s.toggle("sms-2")
        assertEquals(2, s.count)
        // A long-press while selecting toggles like a tap.
        s = s.longPress("sms-2")
        assertEquals(setOf("sms-1"), s.keys)
        s = s.toggle("sms-1")
        assertFalse(s.isActive)
    }

    @Test
    fun retainDropsMessagesThatAreGone() {
        val s = MessageSelection(setOf("sms-1", "mms-1", "sms-3"))
        assertEquals(setOf("sms-1", "sms-3"), s.retain(setOf("sms-1", "sms-3", "sms-4")).keys)
        assertTrue(s.retain(setOf("sms-1", "mms-1", "sms-3")) === s)
        assertFalse(s.retain(emptySet()).isActive)
    }

    @Test
    fun pickReturnsSelectedMessagesOldestFirstWhateverTheTapOrder() {
        val a = message(1, "first", 100)
        val b = message(2, "second", 200)
        val c = message(1, "mms", 150, mms = true)
        val s = MessageSelection.None.longPress("sms-2").toggle("sms-1").toggle("mms-1")
        assertEquals(listOf(a, c, b), s.pick(listOf(b, a, c)))
    }

    @Test
    fun forwardTextJoinsInTimeOrderAndSkipsMediaOnly() {
        val text = ForwardText.join(
            listOf(
                message(3, "  see you there ", 300),
                message(1, "Are we on?", 100),
                message(2, "", 200, mms = true),
                message(4, "", 400, mms = true, subject = "Photos"),
            ),
        )
        assertEquals("Are we on?\nsee you there\nPhotos", text)
        assertEquals("", ForwardText.join(emptyList()))
    }

    @Test
    fun forwardTextCanKeepTheSubjectAboveTheBody() {
        val mms = message(1, "Dinner at 8", 100, mms = true, subject = "Tonight")
        assertEquals("Dinner at 8", ForwardText.join(listOf(mms)))
        assertEquals("Tonight\nDinner at 8", ForwardText.join(listOf(mms), withSubject = true))
        // A subject that only repeats the body is not said twice.
        assertEquals("Hi", ForwardText.join(listOf(message(2, "Hi", 200, mms = true, subject = "Hi")), withSubject = true))
    }

    @Test
    fun selectionHasCodeOnlyForSelectedBubblesWithACode() {
        fun bubble(m: Message, code: OtpMatch?) = ConversationEntry.Bubble(m, code, showMeta = true)
        val plain = message(1, "see you", 100)
        val otp = message(2, "Your code is 123456", 200)
        val entries = listOf(bubble(otp, OtpMatch("123456", 0.9f, 13, 19)), bubble(plain, null))
        assertTrue(selectionHasCode(entries, MessageSelection.None.longPress("sms-2")))
        assertTrue(selectionHasCode(entries, MessageSelection.None.longPress("sms-1").toggle("sms-2")))
        assertFalse(selectionHasCode(entries, MessageSelection.None.longPress("sms-1")))
        assertFalse(selectionHasCode(entries, MessageSelection.None))
        assertFalse(selectionHasCode(null, MessageSelection.None.longPress("sms-2")))
    }

    @Test
    fun detailRowsForAnIncomingMms() {
        val sims = listOf(SimCard(2, 1, "Work", null, 0))
        val rows = MessageDetailRows.build(
            message = message(9, "hi", 1_700_000_000_000, mms = true),
            details = MessageDetails(sentMillis = 1_699_999_990_000, receivedMillis = 1_700_000_000_000, sizeBytes = 2048),
            label = { if (it == "+15550100199") "Mara" else it },
            threadAddresses = listOf("+15550100199"),
            sims = sims,
            zone = ZoneOffset.UTC,
            locale = Locale.US,
        ).associate { it.label to it.value }
        assertEquals("MMS", rows["Type"])
        assertEquals("Mara (+15550100199)", rows["From"])
        assertEquals("14 Nov 2023, 22:13:10", rows["Sent"])
        assertEquals("14 Nov 2023, 22:13:20", rows["Received"])
        assertEquals("SIM 2 · Work", rows["SIM"])
        assertEquals("2 KB", rows["Size"])
        assertEquals("Received", rows["Status"])
    }

    @Test
    fun detailRowsForAnOutgoingSmsWithoutProviderDetails() {
        val rows = MessageDetailRows.build(
            message = message(9, "hi", 1_700_000_000_000, out = true),
            details = null,
            label = { it },
            threadAddresses = listOf("+15550100199"),
            sims = emptyList(),
            zone = ZoneOffset.UTC,
            locale = Locale.US,
        )
        assertEquals(listOf("Type", "To", "Sent", "Status"), rows.map { it.label })
        assertEquals("+15550100199", rows[1].value)
        assertEquals("Delivered", rows.last().value)
    }
}
