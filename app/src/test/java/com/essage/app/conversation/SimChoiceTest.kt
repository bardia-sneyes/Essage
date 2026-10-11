package com.essage.app.conversation

import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.PendingMms
import com.essage.core.telephony.SimCard
import org.junit.Assert.assertEquals
import org.junit.Test

class SimChoiceTest {
    private val sim1 = SimCard(subscriptionId = 3, slotIndex = 0, label = "Work", number = null, color = 0)
    private val sim2 = SimCard(subscriptionId = 7, slotIndex = 1, label = "Home", number = null, color = 0)
    private val both = listOf(sim1, sim2)

    private fun message(id: Long, sub: Int, pending: Boolean = false) = Message(
        id = id,
        threadId = 1L,
        address = "+15550100",
        body = "hi",
        dateMillis = id,
        direction = Direction.Incoming,
        status = MessageStatus.Received,
        read = true,
        isMms = pending,
        subscriptionId = sub,
        pendingDownload = if (pending) PendingMms(1000, null, downloading = false) else null,
    )

    @Test
    fun singleSimLetsSystemPick() {
        assertEquals(-1, SimChoice.pick(listOf(sim1), listOf(message(1, 3)), preferred = 3, systemDefault = 3))
        assertEquals(-1, SimChoice.pick(emptyList(), emptyList(), preferred = -1, systemDefault = -1))
    }

    @Test
    fun newestMessageInThreadWins() {
        val messages = listOf(message(1, 3), message(2, 7))
        assertEquals(7, SimChoice.pick(both, messages, preferred = 3, systemDefault = 3))
    }

    @Test
    fun skipsMessagesFromRemovedSimsAndPendingNotifications() {
        val messages = listOf(message(1, 3), message(2, 99), message(3, 7, pending = true))
        assertEquals(3, SimChoice.pick(both, messages, preferred = 7, systemDefault = 7))
    }

    @Test
    fun fallsBackToPreferredThenSystemThenFirst() {
        assertEquals(7, SimChoice.pick(both, emptyList(), preferred = 7, systemDefault = 3))
        assertEquals(3, SimChoice.pick(both, emptyList(), preferred = -1, systemDefault = 3))
        assertEquals(3, SimChoice.pick(both, emptyList(), preferred = 42, systemDefault = -1))
    }

    @Test
    fun nextCyclesThroughSims() {
        assertEquals(7, SimChoice.next(both, 3))
        assertEquals(3, SimChoice.next(both, 7))
        assertEquals(3, SimChoice.next(both, -1))
    }

    @Test
    fun markersOnlyWithTwoSims() {
        assertEquals(emptyMap<Int, String>(), SimChoice.markers(listOf(sim1)))
        assertEquals(mapOf(3 to "SIM 1", 7 to "SIM 2"), SimChoice.markers(both))
    }
}
