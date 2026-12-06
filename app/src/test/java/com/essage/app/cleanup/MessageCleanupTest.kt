package com.essage.app.cleanup

import com.essage.app.inbox.InboxItem
import com.essage.app.inbox.InboxLists
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageCleanupTest {
    private fun item(id: Long, category: MessageCategory, pinned: Boolean = false) = InboxItem(
        conversation = Conversation(id, listOf(Recipient("+1555$id", null, null)), "hi", 1_000L, 0),
        code = null,
        category = category,
        isPinned = pinned,
    )

    private fun lists(vararg items: InboxItem) = InboxLists(emptyList(), items.toList(), emptyList(), settled = true)

    @Test
    fun spamThreadsSkipsPinned() {
        val l = lists(item(1, MessageCategory.Spam), item(2, MessageCategory.Spam, pinned = true), item(3, MessageCategory.Personal))
        assertEquals(listOf(1L), MessageCleanup.spamThreads(l))
    }

    @Test
    fun aThreadThatStoppedBeingSpamIsSpared() {
        val before = lists(item(1, MessageCategory.Spam), item(2, MessageCategory.Spam))
        val after = lists(item(1, MessageCategory.Personal), item(2, MessageCategory.Spam))
        assertEquals(listOf(2L), MessageCleanup.confirmedSpam(before, after))
    }

    @Test
    fun oldMessagesAreDeletedAYearAtATime() {
        val year = 365L * 24 * 60 * 60 * 1000
        val steps = MessageCleanup.cutoffSteps(cutoffMillis = 10 * year + 5, firstMillis = 2 * year, stepMillis = year)
        assertEquals(listOf(3 * year, 4 * year, 5 * year, 6 * year, 7 * year, 8 * year, 9 * year, 10 * year, 10 * year + 5), steps)
    }

    @Test
    fun aRecentCutoffIsOneStep() {
        assertEquals(listOf(50L), MessageCleanup.cutoffSteps(cutoffMillis = 50, firstMillis = 100, stepMillis = 10))
        assertEquals(listOf(110L), MessageCleanup.cutoffSteps(cutoffMillis = 110, firstMillis = 100, stepMillis = 10))
    }
}
