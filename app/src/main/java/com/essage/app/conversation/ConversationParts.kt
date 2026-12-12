package com.essage.app.conversation

import com.essage.core.designsystem.theme.directionOf
import com.essage.core.designsystem.theme.rememberPersianText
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.essage.app.R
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

private const val NO_VALUE = Long.MIN_VALUE

/** Keeps the open schedule picker's target over a rotation (an empty list is "no target"). */
internal val ScheduleTargetSaver = listSaver<ScheduleTarget?, Long>(
    save = { target -> if (target == null) emptyList() else listOf(target.id ?: NO_VALUE, target.currentMillis ?: NO_VALUE) },
    restore = { saved ->
        if (saved.size < 2) null
        else ScheduleTarget(saved[0].takeIf { it != NO_VALUE }, saved[1].takeIf { it != NO_VALUE })
    },
)

/**
 * A suggested reply: the text as written, on a glass pill. Replies float in one after another
 * ([index] is the place in that stagger).
 */
@Composable
internal fun SuggestionChip(text: String, index: Int, onClick: () -> Unit) {
    val haptics = rememberEssageHaptics()
    val colors = EssageTheme.colors
    val appear = rememberEntrance(text, index, play = true)
    val useLabel = stringResource(R.string.conv_use_reply)
    Row(
        Modifier
            .minimumInteractiveComponentSize()
            .entrance({ appear.value }, distance = 10.dp, scaleFrom = 0.9f)
            .glass(EssageTheme.shapes.pill, colors)
            .clip(EssageTheme.shapes.pill)
            .clickable(role = Role.Button, onClickLabel = useLabel) {
                haptics.tick()
                onClick()
            }
            .padding(horizontal = EssageTheme.spacing.chipH, vertical = EssageTheme.spacing.s + EssageTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (index == 0) Glyph(GlyphType.Sparkle, size = 13.dp, color = colors.accentText)
        Text(
            text = rememberPersianText(text),
            style = EssageTheme.typography.label.copy(fontSize = 14.sp, lineHeight = 18.sp, textDirection = directionOf(text)),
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
            stringResource(R.string.conv_blocked_banner),
            style = EssageTheme.typography.detail,
            color = colors.contentMuted,
            modifier = Modifier.weight(1f),
        )
        Tag(text = stringResource(R.string.conv_unblock), onClick = onUnblock)
    }
}

/**
 * Under the header while "Hide each message" keeps messages out of the thread: how many, and a
 * Show / Hide toggle. Laid out like [BlockedBanner].
 */
@Composable
internal fun HiddenNote(count: Int, shown: Boolean, onToggle: () -> Unit) {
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
        Glyph(GlyphType.Mute, size = 18.dp, color = colors.contentMuted)
        Text(
            pluralStringResource(if (shown) R.plurals.conv_hidden_shown else R.plurals.conv_hidden, count, count),
            style = EssageTheme.typography.detail,
            color = colors.contentMuted,
            modifier = Modifier.weight(1f),
        )
        Tag(text = stringResource(if (shown) R.string.conv_hidden_hide else R.string.conv_hidden_show), onClick = onToggle)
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
    val toggleLabel = stringResource(if (open) R.string.conv_hide_summary else R.string.conv_show_summary)
    val stateLabel = stringResource(if (open) R.string.conv_expanded else R.string.conv_collapsed)
    Column(
        Modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .glass(EssageTheme.shapes.l, colors, solid = true)
            .clip(EssageTheme.shapes.l)
            .clickable(role = Role.Button, onClickLabel = toggleLabel) { open = !open }
            .semantics { stateDescription = stateLabel }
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
                stringResource(R.string.conv_summary),
                style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                color = colors.accentText,
            )
            Text(
                text = rememberPersianText(if (open) "" else summary.text),
                style = EssageTheme.typography.detail,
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
                Text(rememberPersianText(summary.text), style = EssageTheme.typography.body.copy(textDirection = TextDirection.Content))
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
    /** Asks the sender to stop its ads; null when this thread has no ad that can be answered. */
    onStopAds: (() -> Unit)? = null,
    /** Opens the system's sound, vibration and priority page for this conversation. */
    onNotifications: (() -> Unit)? = null,
    /** Opens the system's bubble setting for this conversation; null hides it (e.g. inside a bubble). */
    onBubble: (() -> Unit)? = null,
    /** Opens the conversation's details screen. */
    onDetails: (() -> Unit)? = null,
) {
    EssageDialog(title = stringResource(R.string.conv_conversation), onDismiss = onDismiss) {
        if (onDetails != null) {
            EssageButton(text = stringResource(R.string.conv_details), style = EssageButtonStyle.Outline, onClick = onDetails)
        }
        if (canBlock) {
            EssageButton(text = stringResource(if (blocked) R.string.conv_unblock else R.string.conv_block), style = EssageButtonStyle.Outline, onClick = onBlock)
            EssageButton(text = stringResource(if (isSpam) R.string.conv_not_spam else R.string.conv_report_spam), style = EssageButtonStyle.Outline, onClick = onSpam)
        }
        if (onStopAds != null) {
            EssageButton(text = stringResource(R.string.stop_ads), style = EssageButtonStyle.Outline, onClick = onStopAds)
        }
        EssageButton(text = stringResource(if (muted) R.string.conv_unmute else R.string.conv_mute), style = EssageButtonStyle.Outline, onClick = onMute)
        if (onNotifications != null) {
            EssageButton(text = stringResource(R.string.conv_notifications), style = EssageButtonStyle.Outline, onClick = onNotifications)
        }
        if (onBubble != null) {
            EssageButton(text = stringResource(R.string.conv_bubble), style = EssageButtonStyle.Outline, onClick = onBubble)
        }
        EssageButton(text = stringResource(R.string.conv_schedule_message), onClick = onSchedule)
    }
}

@Composable
internal fun MuteDialog(onDismiss: () -> Unit, onPick: (MuteDuration) -> Unit) {
    EssageDialog(
        title = stringResource(R.string.conv_mute_title),
        message = stringResource(R.string.conv_mute_message),
        onDismiss = onDismiss,
    ) {
        MuteDuration.entries.forEach { duration ->
            EssageButton(
                text = duration.displayLabel(),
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
        title = stringResource(R.string.conv_block_title, isolateAlways(address)),
        message = stringResource(R.string.conv_block_message),
        onDismiss = onDismiss,
    ) {
        EssageButton(text = stringResource(R.string.conv_cancel), style = EssageButtonStyle.Outline, onClick = onDismiss)
        EssageButton(text = stringResource(R.string.conv_block_delete), style = EssageButtonStyle.Outline, onClick = { onBlock(true) })
        EssageButton(text = stringResource(R.string.conv_block), onClick = { onBlock(false) })
    }
}

/** [MuteDuration]'s button label in the app language. */
@Composable
fun MuteDuration.displayLabel(): String = when (this) {
    MuteDuration.OneHour -> pluralStringResource(R.plurals.conv_mute_hours, 1, 1)
    MuteDuration.EightHours -> pluralStringResource(R.plurals.conv_mute_hours, 8, 8)
    MuteDuration.OneDay -> pluralStringResource(R.plurals.conv_mute_days, 1, 1)
    MuteDuration.Always -> stringResource(R.string.conv_mute_always)
}
