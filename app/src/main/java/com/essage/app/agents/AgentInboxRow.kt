package com.essage.app.agents

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.ui.EssageDialog
import com.essage.app.util.TimeFormat
import com.essage.core.agents.AgentThread
import com.essage.core.agents.MessageState
import com.essage.core.agents.Role
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * An agent in the inbox, laid out like a conversation row: its avatar (with the agent badge),
 * name, time, and the latest line, or "Writing…" while it works. Unread replies ring the avatar
 * and show a count, as texts do.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AgentInboxRow(
    thread: AgentThread,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    val agent = thread.agent
    val unread = thread.unread > 0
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
            .padding(horizontal = spacing.textInset, vertical = spacing.rowV),
        horizontalArrangement = Arrangement.spacedBy(spacing.m + spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentAvatar(name = agent.name, kind = agent.kind, size = 52.dp, accent = unread)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s - spacing.xxs),
            ) {
                Box(Modifier.weight(1f)) {
                    Text(
                        text = agent.name,
                        style = if (unread) type.bodyStrong else type.bodyStrong.copy(fontFamily = type.fonts.medium, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (agent.muted) {
                    Glyph(
                        type = GlyphType.Mute,
                        size = 15.dp,
                        color = colors.contentMuted,
                        modifier = Modifier.semantics { contentDescription = "Muted" },
                    )
                }
                Text(
                    text = TimeFormat.conversationTime(thread.sortMillis, now),
                    style = if (unread) type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold) else type.caption,
                    color = if (unread) colors.accentText else colors.contentMuted,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                val preview = remember(thread.last, thread.busy) { previewOf(thread) }
                Text(
                    text = preview,
                    style = type.body.copy(
                        fontSize = type.body.fontSize * 0.94f,
                        fontStyle = if (thread.busy) FontStyle.Italic else null,
                    ),
                    color = if (unread || thread.busy) colors.content.copy(alpha = 0.86f) else colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (unread) Counter(thread.unread)
            }
        }
    }
}

internal fun previewOf(thread: AgentThread): String {
    if (thread.busy) return "Writing…"
    val last = thread.last ?: return "Say hello to ${thread.agent.name}"
    return when (last.role) {
        Role.Permission -> {
            val request = last.permission
            val tool = request?.toolName?.ifBlank { null } ?: "a tool"
            when (request?.decision) {
                null -> "Wants to use $tool"
                else -> "Asked to use $tool"
            }
        }
        Role.User -> if (last.state == MessageState.Failed) "Not sent: ${last.text}" else "You: ${last.text.replace(Regex("\\s+"), " ")}"
        else -> when {
            last.state == MessageState.Failed && last.text.isBlank() -> "Didn't answer. Tap to try again."
            else -> plainPreview(last.text).ifBlank { "…" }
        }
    }
}

/** Long-press on an agent row. */
@Composable
fun AgentRowDialog(
    thread: AgentThread,
    onDismiss: () -> Unit,
    onSettings: () -> Unit,
    onToggleMute: () -> Unit,
    onMarkRead: () -> Unit,
) {
    EssageDialog(title = thread.agent.name, onDismiss = onDismiss) {
        EssageButton(text = "Settings", style = EssageButtonStyle.Outline, onClick = onSettings)
        EssageButton(text = if (thread.agent.muted) "Unmute" else "Mute", style = EssageButtonStyle.Outline, onClick = onToggleMute)
        if (thread.unread > 0) EssageButton(text = "Mark read", onClick = onMarkRead)
    }
}
