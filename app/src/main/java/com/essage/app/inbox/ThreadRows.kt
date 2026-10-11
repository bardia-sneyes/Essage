package com.essage.app.inbox

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedElement
import com.essage.app.ui.SharedKeys
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.HairlineRule
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * Thread rows with swipe actions, shared by the inbox and the archive. [startAction] is revealed
 * by swiping toward the end edge (right in LTR), [endAction] by swiping toward the start.
 */
internal fun LazyListScope.threadRows(
    items: List<InboxItem>,
    now: Long,
    reduced: Boolean,
    onOpen: (InboxItem) -> Unit,
    onLongPress: (InboxItem) -> Unit,
    startAction: (InboxItem) -> SwipeAction?,
    endAction: (InboxItem) -> SwipeAction?,
) {
    items(
        items = items,
        key = { it.threadId },
        contentType = { "thread" },
    ) { item ->
        Column(
            // New threads fade in, reordered ones (a fresh message) spring to their new slot.
            Modifier.animateItem(
                fadeInSpec = if (reduced) null else EssageMotion.snappy(),
                placementSpec = if (reduced) null else EssageMotion.standard(),
                fadeOutSpec = if (reduced) null else EssageMotion.snappy(),
            ),
        ) {
            SwipeActionsBox(startAction = startAction(item), endAction = endAction(item)) {
                ConversationRow(
                    item = item,
                    now = now,
                    onClick = { onOpen(item) },
                    onLongClick = { onLongPress(item) },
                )
            }
            HairlineRule()
        }
    }
}

/** A mono label introducing a block of rows, e.g. PINNED. */
internal fun LazyListScope.listLabel(key: String, text: String) {
    item(key = key, contentType = "label") {
        Text(
            text = text.uppercase(),
            style = EssageTheme.typography.label,
            color = EssageTheme.colors.contentMuted,
            modifier = Modifier
                .animateItem()
                .padding(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.s),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationRow(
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
                onClickLabel = "Open",
                onLongClickLabel = "More actions",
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
                            // A bare number ("+44 7700...") must not be reordered in a right-to-left UI.
                            style = (if (unread) type.bodyStrong else type.body).copy(textDirection = TextDirection.ContentOrLtr),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = shared,
                        )
                    }
                }
                if (item.isMuted) {
                    Glyph(
                        type = GlyphType.Mute,
                        size = 14.dp,
                        color = colors.contentMuted,
                        modifier = Modifier.semantics { contentDescription = "Muted" },
                    )
                }
                if (item.isPinned) {
                    Glyph(
                        type = GlyphType.Pin,
                        size = 14.dp,
                        color = colors.content,
                        modifier = Modifier.semantics { contentDescription = "Pinned" },
                    )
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
            if (item.code != null || item.isSpam) {
                Spacer(Modifier.height(spacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                    if (item.code != null) Tag(text = item.code, accent = true)
                    if (item.isSpam) Tag(text = "Likely spam", danger = true)
                }
            }
        }
    }
}

/** Long-press menu of a thread row. */
@Composable
internal fun ThreadActionsDialog(
    item: InboxItem,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleRead: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit,
    archived: Boolean,
) {
    val unread = item.conversation.unreadCount > 0
    EssageDialog(title = item.conversation.title, onDismiss = onDismiss) {
        EssageButton(text = "Delete", style = EssageButtonStyle.Outline, onClick = onDelete)
        EssageButton(text = if (archived) "Unarchive" else "Archive", style = EssageButtonStyle.Outline, onClick = onToggleArchive)
        EssageButton(text = if (unread) "Mark read" else "Mark unread", style = EssageButtonStyle.Outline, onClick = onToggleRead)
        if (!archived) {
            EssageButton(text = if (item.isPinned) "Unpin" else "Pin", onClick = onTogglePin)
        }
    }
}
