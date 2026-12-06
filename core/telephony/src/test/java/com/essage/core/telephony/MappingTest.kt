package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MappingTest {

    @Test
    fun smsTypesMapToDirectionAndStatus() {
        assertEquals(Direction.Incoming, smsDirection(SmsType.INBOX))
        assertEquals(Direction.Outgoing, smsDirection(SmsType.SENT))
        assertEquals(MessageStatus.Received, smsMessageStatus(SmsType.INBOX, SmsStatus.NONE))
        assertEquals(MessageStatus.Sent, smsMessageStatus(SmsType.SENT, SmsStatus.NONE))
        assertEquals(MessageStatus.Sent, smsMessageStatus(SmsType.SENT, SmsStatus.PENDING))
        assertEquals(MessageStatus.Delivered, smsMessageStatus(SmsType.SENT, SmsStatus.COMPLETE))
        assertEquals(MessageStatus.Failed, smsMessageStatus(SmsType.SENT, SmsStatus.FAILED))
        assertEquals(MessageStatus.Sending, smsMessageStatus(SmsType.OUTBOX, SmsStatus.NONE))
        assertEquals(MessageStatus.Sending, smsMessageStatus(SmsType.QUEUED, SmsStatus.NONE))
        assertEquals(MessageStatus.Failed, smsMessageStatus(SmsType.FAILED, SmsStatus.NONE))
    }

    @Test
    fun mmsBoxesMapToDirectionAndStatus() {
        assertEquals(Direction.Incoming, mmsDirection(MmsBox.INBOX))
        assertEquals(Direction.Outgoing, mmsDirection(MmsBox.OUTBOX))
        assertEquals(MessageStatus.Received, mmsMessageStatus(MmsBox.INBOX))
        assertEquals(MessageStatus.Sent, mmsMessageStatus(MmsBox.SENT))
        assertEquals(MessageStatus.Sending, mmsMessageStatus(MmsBox.OUTBOX))
        assertEquals(MessageStatus.Failed, mmsMessageStatus(MmsBox.FAILED))
        assertEquals(1_700_000_000_000L, mmsDateToMillis(1_700_000_000L))
    }

    @Test
    fun mmsDeliveryReportMarksSentAsDelivered() {
        assertEquals(MessageStatus.Delivered, mmsMessageStatus(MmsBox.SENT, MmsTokens.STATUS_RETRIEVED))
        assertEquals(MessageStatus.Sent, mmsMessageStatus(MmsBox.SENT, 0))
        // A status on an incoming message is not a delivery report.
        assertEquals(MessageStatus.Received, mmsMessageStatus(MmsBox.INBOX, MmsTokens.STATUS_RETRIEVED))
    }

    @Test
    fun mmsExpiryAcceptsAbsoluteAndRelativeSeconds() {
        val now = 1_700_000_000_000L
        assertEquals(1_700_604_800_000L, mmsExpiryToMillis(1_700_604_800L, now))
        assertEquals(now + 604_800_000L, mmsExpiryToMillis(604_800L, now))
    }

    @Test
    fun alphanumericSenderIds() {
        assertTrue(isAlphanumericAddress("BANK-ALERT"))
        assertTrue(isAlphanumericAddress("someone@example.com"))
        assertFalse(isAlphanumericAddress("+1 (555) 010-0123"))
        assertFalse(isAlphanumericAddress("12345"))
    }

    @Test
    fun recipientIdsParsing() {
        assertEquals(listOf(3L, 7L, 12L), parseRecipientIds("3 7  12"))
        assertEquals(emptyList<Long>(), parseRecipientIds(null))
        assertEquals(emptyList<Long>(), parseRecipientIds(""))
    }

    @Test
    fun partsAreJoinedPerSender() {
        val joined = joinParts(
            listOf(
                SmsPart("+1555", "Hello ", 100L),
                SmsPart("BANK", "Code 1234", 300L),
                SmsPart("+1555", "world", 200L),
            ),
        )
        assertEquals(
            listOf(
                JoinedSms("+1555", "Hello world", 100L, firstIndex = 0),
                JoinedSms("BANK", "Code 1234", 300L, firstIndex = 1),
            ),
            joined,
        )
        assertTrue(joinParts(emptyList()).isEmpty())
    }

    @Test
    fun gsmDeliveryStatus() {
        assertEquals(SmsStatus.COMPLETE, deliveryReportStatus(0x00, is3gpp2 = false))
        assertEquals(SmsStatus.PENDING, deliveryReportStatus(0x20, is3gpp2 = false))
        assertEquals(SmsStatus.FAILED, deliveryReportStatus(0x40, is3gpp2 = false))
        assertEquals(SmsStatus.FAILED, deliveryReportStatus(0x65, is3gpp2 = false))
    }

    @Test
    fun cdmaDeliveryStatus() {
        val delivered = (0 shl 24) or (2 shl 16)
        val temporary = (2 shl 24) or (4 shl 16)
        val permanent = (3 shl 24) or (4 shl 16)
        assertEquals(SmsStatus.COMPLETE, deliveryReportStatus(delivered, is3gpp2 = true))
        assertEquals(SmsStatus.PENDING, deliveryReportStatus(temporary, is3gpp2 = true))
        assertEquals(SmsStatus.FAILED, deliveryReportStatus(permanent, is3gpp2 = true))
    }

    @Test
    fun messageOrderIsByDateThenSmsFirst() {
        fun msg(id: Long, date: Long, mms: Boolean) = Message(
            id = id,
            threadId = 1,
            address = "+1555",
            body = "",
            dateMillis = date,
            direction = Direction.Incoming,
            status = MessageStatus.Received,
            read = true,
            isMms = mms,
            subscriptionId = -1,
        )
        val sorted = listOf(msg(2, 200, false), msg(1, 100, true), msg(1, 100, false))
            .sortedWith(MessageOrder)
        assertEquals(listOf(100L to false, 100L to true, 200L to false), sorted.map { it.dateMillis to it.isMms })
    }
}
