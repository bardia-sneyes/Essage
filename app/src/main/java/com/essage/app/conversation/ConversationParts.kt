package com.essage.app.conversation

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import com.essage.app.ui.EssageDialog
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.ExtractionType
import com.essage.core.intelligence.ThreadSummary

/** What the schedule picker is for: the draft ([id] null) or moving a scheduled message. */
internal data class ScheduleTarget(val id: Long?, val currentMillis: Long?)

/**
 * A suggested reply: the text as written, on a glass pill. Replies float in one after another
 * ([index] is the place in that stagger).
 */
@Composable
internal fun SuggestionChip(text: String, index: Int, onClick: () -> Unit) {
    val haptics = rememberEssageHaptics()
    val colors = EssageTheme.colors
    val appear = rememberEntrance(text, index, play = true)
    Row(
        Modifier
            .entrance({ appear.value }, distance = 10.dp, scaleFrom = 0.9f)
            .glass(EssageTheme.shapes.pill, colors)
            .clip(EssageTheme.shapes.pill)
            .clickable(role = Role.Button, onClickLabel = "Use reply") {
                haptics.tick()
                onClick()
            }
            .padding(horizontal = EssageTheme.spacing.chipH, vertical = EssageTheme.spacing.s + EssageTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (index == 0) Glyph(GlyphType.Sparkle, size = 13.dp, color = colors.accentText)
        Text(
            text = text,
            style = EssageTheme.typography.label.copy(fontSize = 14.sp, lineHeight = 18.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Shown under the header of a blocked 1:1 thread. */
@Composable
internal fun BlockedBanner(onUnblock: () -> Unit) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    Row(
        Modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .glass(EssageTheme.shapes.l, colors, solid = true)
            .padding(start = spacing.cardPadding, end = spacing.s + spacing.xxs, top = spacing.s + spacing.xxs, bottom = spacing.s + spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s + spacing.xxs),
    ) {
        Glyph(GlyphType.Block, size = 18.dp, color = colors.danger)
        Text(
            "Blocked. New texts from this number are dropped.",
            style = EssageTheme.typography.caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
            color = colors.contentMuted,
            modifier = Modifier.weight(1f),
        )
        Tag(text = "Unblock", onClick = onUnblock)
    }
}

/** A collapsed Summary card at the top of long threads; tap to read it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SummaryBlock(summary: ThreadSummary) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = EssageMotion.standard<Float>().orSnap(reduced),
        label = "summaryChevron",
    )
    Column(
        Modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .glass(EssageTheme.shapes.l, colors, solid = true)
            .clip(EssageTheme.shapes.l)
            .clickable(onClickLabel = if (open) "Hide summary" else "Show summary") { open = !open }
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
            .animateContentSize(EssageMotion.standard<IntSize>().orSnap(reduced)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.cardPadding, vertical = spacing.s + spacing.xxs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Glyph(GlyphType.Sparkle, size = 15.dp, color = colors.accentText)
            Text(
                "Summary",
                style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                color = colors.accentText,
            )
            Text(
                text = if (open) "" else summary.text,
                style = EssageTheme.typography.caption.copy(fontSize = 13.sp, lineHeight = 17.sp),
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Glyph(
                GlyphType.ChevronDown,
                size = 16.dp,
                color = colors.contentMuted,
                modifier = Modifier.graphicsLayer { rotationZ = turn },
            )
        }
        if (open) {
            Column(
                Modifier.padding(start = spacing.cardPadding, end = spacing.cardPadding, bottom = spacing.cardPadding),
                verticalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text(summary.text, style = EssageTheme.typography.body)
                val facts = summary.keyFacts.filter { it.type != ExtractionType.AccountNumber }.take(MAX_FACTS)
                if (facts.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                        verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                    ) {
                        facts.forEach { Tag(text = it.text.trim()) }
                    }
                }
            }
        }
    }
}

private const val MAX_FACTS = 4

/** The header's overflow: schedule, mute and block. */
@Composable
internal fun ConversationMenu(
    muted: Boolean,
    canBlock: Boolean,
    blocked: Boolean,
    onDismiss: () -> Unit,
    onSchedule: () -> Unit,
    onMute: () -> Unit,
    onBlock: () -> Unit,
    /** True when the thread is spam now ("Not spam"), false otherwise ("Report spam"). */
    isSpam: Boolean = false,
    onSpam: () -> Unit = {},
    /** Opens the system's sound, vibration and priority page for this conversation. */
    onNotifications: (() -> Unit)? = null,
    /** Opens the system's bubble setting for this conversation; null hides it (e.g. inside a bubble). */
    onBubble: (() -> Unit)? = null,
    /** Opens the conversation's details screen. */
    onDetails: (() -> Unit)? = null,
) {
    EssageDialog(title = "Conversation", onDismiss = onDismiss) {
        if (onDetails != null) {
            EssageButton(text = "Details", style = EssageButtonStyle.Outline, onClick = onDetails)
        }
        if (canBlock) {
            EssageButton(text = if (blocked) "Unblock" else "Block", style = EssageButtonStyle.Outline, onClick = onBlock)
            EssageButton(text = if (isSpam) "Not spam" else "Report spam", style = EssageButtonStyle.Outline, onClick = onSpam)
        }
        EssageButton(text = if (muted) "Unmute" else "Mute", style = EssageButtonStyle.Outline, onClick = onMute)
        if (onNotifications != null) {
            EssageButton(text = "Notifications", style = EssageButtonStyle.Outline, onClick = onNotifications)
        }
        if (onBubble != null) {
            EssageButton(text = "Bubble", style = EssageButtonStyle.Outline, onClick = onBubble)
        }
        EssageButton(text = "Schedule message", onClick = onSchedule)
    }
}

@Composable
internal fun MuteDialog(onDismiss: () -> Unit, onPick: (MuteDuration) -> Unit) {
    EssageDialog(
        title = "Mute notifications",
        message = "No sound or banner for new texts here. One-time codes still pop up.",
        onDismiss = onDismiss,
    ) {
        MuteDuration.entries.forEach { duration ->
            EssageButton(
                text = duration.label,
                style = if (duration == MuteDuration.Always) EssageButtonStyle.Solid else EssageButtonStyle.Outline,
                onClick = { onPick(duration) },
            )
        }
    }
}

/** Block confirmation; blocking can also delete the conversation. */
@Composable
internal fun BlockDialog(address: String, onDismiss: () -> Unit, onBlock: (deleteThread: Boolean) -> Unit) {
    EssageDialog(
        title = "Block $address?",
        message = "New texts from this number are dropped without a notification. " +
            "Phone numbers are also blocked for calls.",
        onDismiss = onDismiss,
    ) {
        EssageButton(text = "Cancel", style = EssageButtonStyle.Outline, onClick = onDismiss)
        EssageButton(text = "Block & delete", style = EssageButtonStyle.Outline, onClick = { onBlock(true) })
        EssageButton(text = "Block", onClick = { onBlock(false) })
    }
}
