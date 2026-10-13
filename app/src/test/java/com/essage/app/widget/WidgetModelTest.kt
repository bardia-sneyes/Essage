package com.essage.app.widget

import com.essage.app.inbox.InboxItem
import com.essage.app.inbox.InboxLists
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetModelTest {
    private val now = 10_000_000L

    private fun item(id: Long, minutesAgo: Long, unread: Int = 0, code: String? = null, category: MessageCategory = MessageCategory.Personal, snippet: String = "hi") =
        InboxItem(
            conversation = Conversation(id, listOf(Recipient("+1555$id", "Person $id", null)), snippet, now - minutesAgo * 60_000, unread),
            code = code,
            category = category,
        )

    @Test
    fun unreadFirstSpamLeftOut() {
        val lists = InboxLists(
            pinned = emptyList(),
            inbox = listOf(item(1, 1, unread = 2), item(2, 2), item(3, 3, unread = 1, category = MessageCategory.Spam), item(4, 4, unread = 1)),
            archived = emptyList(),
        )
        val model = WidgetModel.of(lists, now)
        assertEquals(listOf(1L, 4L), model.rows.map { it.threadId })
        assertEquals(2, model.unreadThreads)
    }

    @Test
    fun recentWhenNothingUnread() {
        val lists = InboxLists(emptyList(), listOf(item(1, 5), item(2, 1)), emptyList())
        assertEquals(listOf(2L, 1L), WidgetModel.of(lists, now).rows.map { it.threadId })
    }

    @Test
    fun onlyAFreshCodeShows() {
        val fresh = InboxLists(emptyList(), listOf(item(1, 3, code = "123456", category = MessageCategory.Otp)), emptyList())
        assertEquals("123456", WidgetModel.of(fresh, now).code?.code)
        val stale = InboxLists(emptyList(), listOf(item(1, 30, code = "123456", category = MessageCategory.Otp)), emptyList())
        assertNull(WidgetModel.of(stale, now).code)
    }

    @Test
    fun quoteLineLeftOutOfRows() {
        val lists = InboxLists(emptyList(), listOf(item(1, 1, unread = 1, snippet = "> Lunch?\nSure")), emptyList())
        assertEquals("Sure", WidgetModel.of(lists, now).rows.single().text)
    }
}
