package com.essage.app.conversation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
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
import com.essage.app.ui.EssageDialog
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.HairlineRule
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.ExtractionType
import com.essage.core.intelligence.ThreadSummary

/** What the schedule picker is for: the draft ([id] null) or moving a scheduled message. */
internal data class ScheduleTarget(val id: Long?, val currentMillis: Long?)

/** A suggested reply: the text as written (not upper-cased), in a bordered box. */
@Composable
internal fun SuggestionChip(text: String, onClick: () -> Unit) {
    val haptics = rememberEssageHaptics()
    Text(
        text = text,
        style = EssageTheme.typography.body,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .border(EssageTheme.stroke.regular, EssageTheme.colors.line)
            .clickable(role = Role.Button, onClickLabel = "Use reply") {
                haptics.tick()
                onClick()
            }
            .padding(horizontal = EssageTheme.spacing.m, vertical = EssageTheme.spacing.s),
    )
}

/** Shown under the header of a blocked 1:1 thread. */
@Composable
internal fun BlockedBanner(onUnblock: () -> Unit) {
    val spacing = EssageTheme.spacing
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.l, vertical = spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Tag(text = "Blocked", danger = true)
            Text(
                "New texts from this number are dropped.",
                style = EssageTheme.typography.caption,
                color = EssageTheme.colors.contentMuted,
                modifier = Modifier.weight(1f),
            )
            Tag(text = "Unblock", onClick = onUnblock)
        }
        HairlineRule()
    }
}

/** A collapsed SUMMARY line at the top of long threads; tap to read it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SummaryBlock(summary: ThreadSummary) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = if (open) "Hide summary" else "Show summary") { open = !open }
                .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
                .padding(horizontal = spacing.l, vertical = spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            Text("SUMMARY", style = EssageTheme.typography.label, color = colors.accentText)
            Text(
                text = if (open) "" else summary.text,
                style = EssageTheme.typography.caption,
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(if (open) "HIDE" else "SHOW", style = EssageTheme.typography.label, color = colors.contentMuted)
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(EssageMotion.standard<IntSize>().orSnap(reduced)) +
                fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)),
            exit = shrinkVertically(EssageMotion.snappy<IntSize>().orSnap(reduced)) +
                fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)),
        ) {
            Column(
                Modifier.padding(start = spacing.l, end = spacing.l, bottom = spacing.m),
                verticalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text(summary.text, style = EssageTheme.typography.body)
                val facts = summary.keyFacts.filter { it.type != ExtractionType.AccountNumber }.take(MAX_FACTS)
                if (facts.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                        verticalArrangement = Arrangement.spacedBy(spacing.xs),
                    ) {
                        facts.forEach { Tag(text = it.text.trim()) }
                    }
                }
            }
        }
        HairlineRule()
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
) {
    EssageDialog(title = "Conversation", onDismiss = onDismiss) {
        if (canBlock) {
            EssageButton(text = if (blocked) "Unblock" else "Block", style = EssageButtonStyle.Outline, onClick = onBlock)
        }
        EssageButton(text = if (muted) "Unmute" else "Mute", style = EssageButtonStyle.Outline, onClick = onMute)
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
