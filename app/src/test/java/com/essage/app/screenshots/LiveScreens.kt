package com.essage.app.screenshots

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.essage.app.conversation.ConversationActions
import com.essage.app.conversation.ConversationContent
import com.essage.app.conversation.ConversationEntries
import com.essage.app.conversation.ConversationViewState
import com.essage.app.conversation.ImageViewer
import com.essage.app.conversation.MessageSelection
import com.essage.app.conversation.SelectionActions
import com.essage.app.inbox.InboxClassifier
import com.essage.app.inbox.InboxContent
import com.essage.app.inbox.InboxFilter
import com.essage.app.inbox.InboxItem
import com.essage.app.inbox.InboxUiState
import com.essage.app.inbox.ThreadActionsDialog
import com.essage.app.settings.BlockedContent
import com.essage.app.ui.ShowUndoNotices
import com.essage.app.ui.UndoNotice
import com.essage.app.ui.UndoNotices
import com.essage.core.data.ScheduledMessage
import com.essage.core.data.ScheduledState
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Attachment
import kotlinx.coroutines.launch

/** Screens that answer to touches the way the app does, on made-up data held in memory. */
internal class LiveInbox(threads: List<InboxItem>, private val archived: List<InboxItem> = emptyList()) {
    private var all by mutableStateOf(threads)
    private var filter by mutableStateOf(InboxFilter.All)
    private var menuFor by mutableStateOf<InboxItem?>(null)

    val unread: Int get() = all.count { it.conversation.unreadCount > 0 && !it.isSpam }

    fun change(threadId: Long, to: (InboxItem) -> InboxItem) {
        all = all.map { if (it.threadId == threadId) to(it) else it }
    }

    fun setUnread(threadId: Long, count: Int) = change(threadId) { it.copy(conversation = it.conversation.copy(unreadCount = count)) }

    private fun state(): InboxUiState {
        val shown = InboxClassifier.filter(all, filter)
        return Fakes.inboxPopulated.copy(
            filter = filter,
            filters = InboxClassifier.available(all, filter),
            pinned = shown.filter { it.isPinned },
            items = shown.filterNot { it.isPinned },
            archived = archived,
            unreadThreads = unread,
        )
    }

    @Composable
    fun Content(onOpenSearch: () -> Unit = {}) {
        val snackbar = remember { EssageSnackbarHostState() }
        val scope = rememberCoroutineScope()
        InboxContent(
            state = state(),
            snackbar = snackbar,
            onOpenConversation = { _, _ -> },
            onNewMessage = {},
            onOpenSettings = {},
            onOpenSearch = onOpenSearch,
            onOpenArchived = {},
            onSelectFilter = { filter = it },
            onLongPress = { menuFor = it },
            onArchive = {},
            onDelete = {},
            onMarkAllRead = { all = all.map { it.copy(conversation = it.conversation.copy(unreadCount = 0)) } },
        )
        menuFor?.let { item ->
            ThreadActionsDialog(
                item = item,
                archived = false,
                onDismiss = { menuFor = null },
                onTogglePin = {},
                onToggleRead = {},
                onToggleArchive = {},
                onDelete = {},
                onSpam = {
                    menuFor = null
                    change(item.threadId) { it.copy(category = MessageCategory.Spam) }
                    scope.launch {
                        if (snackbar.show("${item.conversation.title} moved to Spam", "Undo", 5_000)) change(item.threadId) { item }
                    }
                },
            )
        }
    }

    companion object {
        /** The made-up inbox [copies] times over: enough to scroll. */
        fun threads(copies: Int = 4): List<InboxItem> = List(copies) { copy ->
            Fakes.inboxItems.map { it.copy(conversation = it.conversation.copy(threadId = it.threadId + 1_000L * copy)) }
        }.flatten()
    }
}

/** A conversation whose scheduled messages can be sent and canceled, and whose messages can be selected. */
internal class LiveConversation(scheduled: List<ScheduledMessage> = emptyList()) {
    var scheduled by mutableStateOf(scheduled)
    var selection by mutableStateOf(MessageSelection.None)
    val notices = UndoNotices()
    private var photo by mutableStateOf<Attachment?>(null)
    var sent = 0
    var discarded = 0

    @Composable
    fun Content() {
        val snackbar = remember { EssageSnackbarHostState() }
        ShowUndoNotices(notices, snackbar)
        ConversationContent(
            state = ConversationViewState(
                threadId = 1,
                membersHint = 1,
                header = Fakes.oneToOneHeader,
                entries = Fakes.oneToOneEntries,
                sims = emptyList(),
                subscriptionId = 1,
                mutedUntil = null,
                blocked = false,
                scheduled = scheduled,
                replies = emptyList(),
                summary = null,
                draft = "",
                attachments = emptyList(),
                canScheduleExact = true,
                now = Fakes.now,
                searchQuery = null,
                flashKey = null,
                selection = selection,
            ),
            listState = rememberLazyListState(),
            snackbar = snackbar,
            actions = ConversationActions(
                onBack = {}, onOpenMenu = {}, onUnblock = {}, onAllowExact = {},
                onSendScheduledNow = { id ->
                    sent++
                    scheduled = scheduled.map { if (it.id == id) it.copy(state = ScheduledState.Sending) else it }
                },
                onEditScheduled = {},
                onCancelScheduled = { id ->
                    val message = scheduled.first { it.id == id }
                    scheduled = scheduled - message
                    notices.offer(UndoNotice("Scheduled message canceled", expired = { discarded++ }) { scheduled = scheduled + message })
                },
                onLongPressMessage = {}, onRetry = {}, onCopyCode = {}, onOpenAttachment = { photo = it },
                onDownload = {}, onChip = {}, onDraftChange = {}, onAttach = {}, onRemoveAttachment = {},
                onChooseSim = {}, onSend = {}, onSchedule = {}, onReply = {},
                selection = SelectionActions(
                    onClose = { selection = MessageSelection.None },
                    onCopy = {}, onForward = {}, onShare = {}, onStar = {}, onDelete = {}, onDetails = {}, onReply = {},
                ),
                onToggleSelect = { selection = selection.toggle(ConversationEntries.keyOf(it)) },
            ),
        )
        photo?.let { ImageViewer(it, onShare = {}, onDismiss = { photo = null }) }
    }
}

/** The blocked list, unblocking with Undo. */
@Composable
internal fun LiveBlocked(numbers: List<String>) {
    var blocked by remember { mutableStateOf(numbers) }
    val snackbar = remember { EssageSnackbarHostState() }
    val scope = rememberCoroutineScope()
    BlockedContent(
        blocked = blocked,
        systemList = true,
        input = "",
        onInputChange = {},
        onBlock = {},
        onUnblock = { address ->
            val before = blocked
            blocked = blocked - address
            scope.launch { if (snackbar.show("Unblocked $address", "Undo", 5_000)) blocked = before }
        },
        snackbar = snackbar,
        onBack = {},
    )
}
