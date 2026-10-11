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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.ConfirmDialog
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

@Composable
fun InboxScreen(
    onOpenConversation: (Long) -> Unit,
    onNewMessage: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val app = LocalContext.current.essageApp
    val viewModel: InboxViewModel = viewModel { InboxViewModel(app.telephony.repository) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<InboxItem?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        EssageTopBar(title = "Essage") {
            GlyphButton(type = GlyphType.Plus, label = "New message", onClick = onNewMessage, accent = true)
            GlyphButton(type = GlyphType.Settings, label = "Settings", onClick = onOpenSettings)
        }
        FilterRow(selected = state.filter, onSelect = viewModel::setFilter)
        Rule(thickness = EssageTheme.stroke.hairline)

        when {
            state.loading -> Spacer(Modifier.weight(1f))
            state.items.isEmpty() -> EmptyInbox(
                filter = state.filter,
                onNewMessage = onNewMessage,
                modifier = Modifier.weight(1f),
            )
            else -> ConversationList(
                items = state.items,
                now = state.now,
                onOpen = onOpenConversation,
                onLongPress = { pendingDelete = it },
                modifier = Modifier.weight(1f),
            )
        }
    }

    pendingDelete?.let { item ->
        ConfirmDialog(
            title = "Delete thread?",
            message = "Every message with ${item.conversation.title} is removed from this phone.",
            confirmLabel = "Delete",
            onConfirm = {
                viewModel.deleteThread(item.conversation.threadId)
                app.notifier.cancelThread(item.conversation.threadId)
                pendingDelete = null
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
    onOpen: (Long) -> Unit,
    onLongPress: (InboxItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = navBars.calculateBottomPadding() + EssageTheme.spacing.xxxl),
    ) {
        items(items, key = { it.conversation.threadId }) { item ->
            Column(Modifier.animateItem()) {
                ConversationRow(
                    item = item,
                    now = now,
                    onClick = { onOpen(item.conversation.threadId) },
                    onLongClick = { onLongPress(item) },
                )
                Rule(thickness = EssageTheme.stroke.hairline, color = EssageTheme.colors.lineSubtle)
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
                    haptics.press()
                    onLongClick()
                },
            )
            .padding(horizontal = spacing.l, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (conversation.isGroup) {
            GroupMonogram(count = conversation.recipients.size, accent = unread)
        } else {
            Monogram(name = conversation.title, accent = unread)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text(
                    text = conversation.title,
                    style = if (unread) type.bodyStrong else type.body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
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
                if (unread) UnreadCount(conversation.unreadCount)
            }
            if (item.code != null) {
                Spacer(Modifier.height(spacing.xs))
                Tag(text = item.code, accent = true)
            }
        }
    }
}

@Composable
private fun UnreadCount(count: Int) {
    Box(
        Modifier
            .background(EssageTheme.colors.content)
            .padding(horizontal = EssageTheme.spacing.s, vertical = EssageTheme.spacing.xxs),
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = EssageTheme.typography.label,
            color = EssageTheme.colors.background,
        )
    }
}

@Composable
private fun EmptyInbox(filter: InboxFilter, onNewMessage: () -> Unit, modifier: Modifier = Modifier) {
    val spacing = EssageTheme.spacing
    Column(
        modifier
            .fillMaxWidth()
            .padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.l),
    ) {
        Spacer(Modifier.height(spacing.xxxl))
        Text(
            text = if (filter == InboxFilter.All) "Nothing here." else "No ${filter.label} threads.",
            style = EssageTheme.typography.display,
        )
        Text(
            text = "TEXTS YOU SEND AND RECEIVE LAND HERE",
            style = EssageTheme.typography.label,
            color = EssageTheme.colors.contentMuted,
        )
        if (filter == InboxFilter.All) {
            EssageButton(text = "New message", onClick = onNewMessage, style = EssageButtonStyle.Accent)
        }
    }
}
