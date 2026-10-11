package com.essage.app.inbox

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedElement
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.HairlineRule
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.telephony.Conversation
import kotlinx.coroutines.launch

/** How long a swiped-away thread can still be brought back. */
private const val UNDO_WINDOW_MILLIS = 5_000L

@Composable
fun InboxScreen(
    onOpenConversation: (Conversation) -> Unit,
    onNewMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val app = LocalContext.current.essageApp
    val viewModel: InboxViewModel = viewModel {
        InboxViewModel(
            repository = app.telephony.repository,
            commitScope = app.appScope,
            onThreadDeleted = app.notifier::cancelThread,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val scope = rememberCoroutineScope()
    var pendingDelete by remember { mutableStateOf<InboxItem?>(null) }

    // The undo window is timed by the snackbar (which stretches it for screen readers). Leaving
    // the screen cancels it, and a cancelled window commits like an expired one.
    val delete: (InboxItem) -> Unit = { item ->
        val threadId = item.conversation.threadId
        viewModel.requestDelete(threadId)
        scope.launch {
            var undone = false
            try {
                undone = snackbar.show(
                    message = "Deleted ${item.conversation.title}",
                    actionLabel = "Undo",
                    durationMillis = UNDO_WINDOW_MILLIS,
                )
            } finally {
                if (undone) viewModel.undoDelete(threadId) else viewModel.commitDelete(threadId)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            EssageTopBar(title = "Essage") {
                SharedBounds(SharedKeys.SEARCH) { shared ->
                    GlyphButton(type = GlyphType.Search, label = "Search", onClick = onOpenSearch, modifier = shared)
                }
                GlyphButton(type = GlyphType.Plus, label = "New message", onClick = onNewMessage, accent = true)
                GlyphButton(type = GlyphType.Settings, label = "Settings", onClick = onOpenSettings)
            }
            FilterRow(selected = state.filter, onSelect = viewModel::setFilter)
            Rule(thickness = EssageTheme.stroke.hairline)

            when {
                state.loading -> SkeletonRows(Modifier.weight(1f))
                state.items.isEmpty() -> EmptyState(
                    title = if (state.filter == InboxFilter.All) "Nothing here." else "No ${state.filter.label} threads.",
                    detail = "Texts you send and receive land here",
                    modifier = Modifier.weight(1f),
                    action = if (state.filter == InboxFilter.All) {
                        { EssageButton(text = "New message", onClick = onNewMessage, style = EssageButtonStyle.Accent) }
                    } else {
                        null
                    },
                )
                else -> ConversationList(
                    items = state.items,
                    now = state.now,
                    onOpen = onOpenConversation,
                    onLongPress = { pendingDelete = it },
                    onToggleRead = viewModel::toggleRead,
                    onDelete = delete,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        EssageSnackbarHost(
            state = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(EssageTheme.spacing.l),
        )
    }

    pendingDelete?.let { item ->
        ConfirmDialog(
            title = "Delete thread?",
            message = "Every message with ${item.conversation.title} is removed from this phone.",
            confirmLabel = "Delete",
            onConfirm = {
                pendingDelete = null
                delete(item)
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun FilterRow(selected: InboxFilter, onSelect: (InboxFilter) -> Unit) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = spacing.l, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        InboxFilter.entries.forEach { filter ->
            Tag(text = filter.label, selected = filter == selected, onClick = { onSelect(filter) })
        }
    }
}

@Composable
private fun ConversationList(
    items: List<InboxItem>,
    now: Long,
    onOpen: (Conversation) -> Unit,
    onLongPress: (InboxItem) -> Unit,
    onToggleRead: (InboxItem) -> Unit,
    onDelete: (InboxItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    val reduced = EssageTheme.reducedMotion
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = navBars.calculateBottomPadding() + EssageTheme.spacing.xxxl),
    ) {
        items(
            items = items,
            key = { it.conversation.threadId },
            contentType = { "thread" },
        ) { item ->
            val unread = item.conversation.unreadCount > 0
            Column(
                // New threads fade in, reordered ones (a fresh message) spring to their new slot.
                Modifier.animateItem(
                    fadeInSpec = if (reduced) null else EssageMotion.snappy(),
                    placementSpec = if (reduced) null else EssageMotion.standard(),
                    fadeOutSpec = if (reduced) null else EssageMotion.snappy(),
                ),
            ) {
                SwipeActionsBox(
                    startAction = SwipeAction(
                        label = if (unread) "Read" else "Unread",
                        glyph = if (unread) GlyphType.Read else GlyphType.Unread,
                        tone = SwipeTone.Accent,
                        onSwipe = { onToggleRead(item) },
                    ),
                    endAction = SwipeAction(
                        label = "Delete",
                        glyph = GlyphType.Trash,
                        tone = SwipeTone.Danger,
                        dismisses = true,
                        onSwipe = { onDelete(item) },
                    ),
                ) {
                    ConversationRow(
                        item = item,
                        now = now,
                        onClick = { onOpen(item.conversation) },
                        onLongClick = { onLongPress(item) },
                    )
                }
                HairlineRule()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(
    item: InboxItem,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    val conversation = item.conversation
    val unread = conversation.unreadCount > 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptics.longPress()
                    onLongClick()
                },
            )
            .padding(horizontal = spacing.l, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SharedElement(SharedKeys.monogram(conversation.threadId)) { shared ->
            if (conversation.isGroup) {
                GroupMonogram(count = conversation.recipients.size, accent = unread, modifier = shared)
            } else {
                Monogram(name = conversation.title, accent = unread, modifier = shared)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                // The box takes the free width; the title inside keeps its own size, so the
                // shared bounds that fly into the conversation header hug the text.
                Box(Modifier.weight(1f)) {
                    SharedBounds(SharedKeys.title(conversation.threadId)) { shared ->
                        Text(
                            text = conversation.title,
                            style = if (unread) type.bodyStrong else type.body,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = shared,
                        )
                    }
                }
                Text(
                    text = TimeFormat.conversationTime(conversation.dateMillis, now),
                    style = if (unread) type.label else type.caption,
                    color = if (unread) colors.content else colors.contentMuted,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text(
                    // An MMS with only a picture has no text to preview.
                    text = conversation.snippet.ifBlank { "Attachment" },
                    style = type.body,
                    color = if (unread) colors.content else colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (unread) Counter(conversation.unreadCount)
            }
            if (item.code != null) {
                Spacer(Modifier.height(spacing.xs))
                Tag(text = item.code, accent = true)
            }
        }
    }
}
