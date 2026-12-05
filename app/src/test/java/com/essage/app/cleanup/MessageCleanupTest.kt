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
}
