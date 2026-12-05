package com.essage.app.notifications

import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickReplyReceiverTest {
    private fun message(id: Long, status: MessageStatus, isMms: Boolean = false) =
        Message(id, 1, "+1555", "hi", 0L, Direction.Outgoing, status, read = true, isMms = isMms, subscriptionId = -1)

    @Test
    fun aFailedStoredReplyCountsAsFailed() {
        val messages = listOf(message(5, MessageStatus.Sent), message(6, MessageStatus.Failed))
        assertTrue(QuickReplyReceiver.isFailed(messages, 6, isMms = false))
        assertFalse(QuickReplyReceiver.isFailed(messages, 5, isMms = false))
    }

    @Test
    fun smsAndMmsIdsAreToldApart() {
        val messages = listOf(message(6, MessageStatus.Failed, isMms = true))
        assertFalse(QuickReplyReceiver.isFailed(messages, 6, isMms = false))
        assertTrue(QuickReplyReceiver.isFailed(messages, 6, isMms = true))
    }
}
