package com.essage.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.conversation.ConversationEntry
import com.essage.app.conversation.MessageBubble
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus

/**
 * Two real message bubbles on a faint panel, drawn at whatever text size is in force. The theme
 * applies the setting app-wide the moment it changes, so this always shows the live result.
 */
@Composable
internal fun TextSizePreview(modifier: Modifier = Modifier) {
    val now = remember { System.currentTimeMillis() }
    val colors = EssageTheme.colors
    val incoming = stringResource(R.string.set_preview_incoming)
    val outgoing = stringResource(R.string.set_preview_outgoing)
    val entries = remember(now, incoming, outgoing) {
        listOf(
            previewEntry(-1, incoming, Direction.Incoming, now, showMeta = false),
            previewEntry(-2, outgoing, Direction.Outgoing, now, showMeta = true),
        )
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.content.copy(alpha = if (colors.isDark) 0.05f else 0.04f))
            .padding(EssageTheme.spacing.m),
        verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.xs),
    ) {
        entries.forEach { e ->
            MessageBubble(
                entry = e,
                simMarkers = emptyMap(),
                now = now,
                flash = false,
                highlight = null,
                onLongPress = {},
                onRetry = {},
                onCopyCode = {},
                onOpenAttachment = {},
                onDownload = {},
            )
        }
    }
}

private fun previewEntry(id: Long, body: String, direction: Direction, now: Long, showMeta: Boolean) =
    ConversationEntry.Bubble(
        message = Message(
            id = id,
            threadId = 0,
            address = "preview",
            body = body,
            dateMillis = now,
            direction = direction,
            status = if (direction == Direction.Incoming) MessageStatus.Received else MessageStatus.Sent,
            read = true,
            isMms = false,
            subscriptionId = -1,
        ),
        code = null,
        showMeta = showMeta,
    )
