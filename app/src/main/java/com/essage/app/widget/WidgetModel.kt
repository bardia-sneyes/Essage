package com.essage.app.widget

import com.essage.app.R
import com.essage.app.conversation.Quotes
import com.essage.app.inbox.InboxLists
import com.essage.app.util.AppText
import com.essage.core.intelligence.ReactionParser

/** What the home screen widget shows: a fresh code, and the threads waiting to be read. Pure. */
data class WidgetModel(
    val code: Code?,
    /** Unread threads, newest first; recent ones when nothing is unread. */
    val rows: List<Row>,
    val unreadThreads: Int,
) {
    data class Code(val code: String, val sender: String, val threadId: Long, val dateMillis: Long)

    data class Row(val threadId: Long, val title: String, val text: String, val dateMillis: Long, val unread: Boolean)

    companion object {
        /** A code stays on the widget this long after it arrived. */
        const val CODE_FRESH_MILLIS = 15 * 60 * 1000L
        const val MAX_ROWS = 4

        val EMPTY = WidgetModel(null, emptyList(), 0)

        fun of(lists: InboxLists, now: Long): WidgetModel {
            val items = (lists.pinned + lists.inbox).filter { !it.isSpam || it.isPinned }
            val code = items
                .filter { it.code != null && now - it.conversation.dateMillis in 0..CODE_FRESH_MILLIS }
                .maxByOrNull { it.conversation.dateMillis }
                ?.let { Code(it.code!!, it.conversation.title, it.threadId, it.conversation.dateMillis) }
            val unread = items.filter { it.conversation.unreadCount > 0 }.sortedByDescending { it.conversation.dateMillis }
            val shown = unread.ifEmpty { items.sortedByDescending { it.conversation.dateMillis } }
                .filter { it.conversation.snippet.isNotEmpty() || it.conversation.unreadCount > 0 }
                .take(MAX_ROWS)
            val rows = shown.map { item ->
                val snippet = Quotes.parse(item.conversation.snippet)?.reply ?: item.conversation.snippet
                Row(
                    threadId = item.threadId,
                    title = item.conversation.title.ifEmpty { AppText.get(R.string.set_unknown) },
                    text = (ReactionParser.preview(snippet) ?: snippet).ifBlank { AppText.get(R.string.set_attachment) }.replace('\n', ' '),
                    dateMillis = item.conversation.dateMillis,
                    unread = item.conversation.unreadCount > 0,
                )
            }
            return WidgetModel(code, rows, unread.size)
        }
    }
}
