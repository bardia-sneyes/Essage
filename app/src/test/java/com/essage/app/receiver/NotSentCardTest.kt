package com.essage.app.receiver

import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotSentCardTest {
    private fun message(id: Long, at: Long, status: MessageStatus, direction: Direction = Direction.Outgoing) =
        Message(id, 1, "+15550001", "On my way", at, direction, status, read = true, isMms = false, subscriptionId = -1)

    @Test
    fun theCardStaysWhileAFailureItStandsForIsStillNotSent() {
        val messages = listOf(message(1, 100, MessageStatus.Failed), message(2, 200, MessageStatus.Sent))
        assertTrue(stillNotSent(messages, sinceMillis = 100))
    }

    @Test
    fun theCardGoesOnceTheFailureWasRetriedOrCorrected() {
        // A retry deletes the failed copy; a late "sent" turns it Sent.
        val messages = listOf(message(1, 100, MessageStatus.Sent), message(2, 200, MessageStatus.Delivered))
        assertFalse(stillNotSent(messages, sinceMillis = 100))
    }

    @Test
    fun anOlderFailureTheCardNeverStoodForDoesNotKeepIt() {
        val messages = listOf(message(1, 50, MessageStatus.Failed), message(2, 200, MessageStatus.Sent))
        assertFalse(stillNotSent(messages, sinceMillis = 100))
    }

    @Test
    fun incomingMessagesNeverCount() {
        val messages = listOf(message(1, 150, MessageStatus.Failed, Direction.Incoming))
        assertFalse(stillNotSent(messages, sinceMillis = 100))
    }
}
