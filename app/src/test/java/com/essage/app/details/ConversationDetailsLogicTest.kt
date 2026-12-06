package com.essage.app.details

import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Test

/** The details screen's thread content and how it waits out the repository's partial first window. */
class ConversationDetailsLogicTest {
    private fun messages(count: Int) = List(count) { i ->
        Message(
            id = i.toLong(),
            threadId = 1L,
            address = "+15550100",
            body = "m$i",
            dateMillis = i.toLong(),
            direction = Direction.Incoming,
            status = MessageStatus.Received,
            read = true,
            isMms = false,
            subscriptionId = -1,
        )
    }

    private fun source(vararg steps: Pair<Long, List<Message>>): Flow<List<Message>> = flow {
        for ((wait, list) in steps) {
            delay(wait)
            emit(list)
        }
    }

    @Test
    fun aFullWindowFollowedByTheWholeThreadShowsOnlyTheWholeThread() = runBlocking {
        val full = messages(200)
        val seen = source(0L to messages(60), 20L to full).withoutPartialWindow(window = 60, patience = 2_000).toList()
        assertEquals(listOf(200), seen.map { it.size })
    }

    @Test
    fun aShortThreadIsShownAtOnce() = runBlocking {
        val seen = source(0L to messages(5)).withoutPartialWindow(window = 60, patience = 10_000).toList()
        assertEquals(listOf(5), seen.map { it.size })
    }

    @Test
    fun aFirstWindowNothingFollowsIsShownAfterThePatience() = runBlocking {
        val seen = source(0L to messages(60)).withoutPartialWindow(window = 60, patience = 50).toList()
        assertEquals(listOf(60), seen.map { it.size })
    }

    @Test
    fun laterEmissionsPassStraightThrough() = runBlocking {
        val seen = source(0L to messages(3), 0L to messages(4), 0L to messages(70)).withoutPartialWindow(window = 60, patience = 10_000).toList()
        assertEquals(listOf(3, 4, 70), seen.map { it.size })
    }

    @Test
    fun contentCountsEveryMessage() {
        val content = ThreadContent.of(messages(7))
        assertEquals(7, content.messageCount)
        assertEquals(0L, content.firstMillis)
    }
}
