package com.essage.app.conversation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.core.designsystem.component.glass
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphButton
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.directionOf
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberPersianText

/** What the selection bar's buttons do. */
internal class SelectionActions(
    val onClose: () -> Unit,
    val onCopy: () -> Unit,
    val onForward: () -> Unit,
    val onShare: () -> Unit,
    val onStar: () -> Unit,
    val onDelete: () -> Unit,
    val onDetails: () -> Unit,
    /** Quote the one picked message in a reply; null hides it. */
    val onReply: (() -> Unit)? = null,
)

/**
 * The conversation header while messages are selected: close, the count (rolling on a spring as
 * it changes) and the actions. Details only shows for a single message.
 */
@Composable
internal fun SelectionTopBar(
    count: Int,
    /** Every selected message is starred already: Star becomes Unstar. */
    allStarred: Boolean,
    actions: SelectionActions,
    modifier: Modifier = Modifier,
) {
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.s, bottom = spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        GlyphButton(type = GlyphType.Close, label = stringResource(R.string.conv_done_selecting), onClick = actions.onClose)
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                val up = targetState > initialState
                if (reduced) {
                    fadeIn(EssageMotion.snappy()) togetherWith fadeOut(EssageMotion.snappy())
                } else {
                    (slideInVertically(EssageMotion.bouncy<IntOffset>()) { if (up) it / 2 else -it / 2 } + fadeIn(EssageMotion.snappy())) togetherWith
                        (slideOutVertically(EssageMotion.snappy<IntOffset>()) { if (up) -it / 2 else it / 2 } + fadeOut(EssageMotion.snappy()))
                }
            },
            label = "selectionCount",
            modifier = Modifier
                .padding(start = spacing.xs)
                .semantics { liveRegion = LiveRegionMode.Polite },
        ) { n ->
            Text(
                text = n.toString(),
                style = EssageTheme.typography.title.copy(fontFeatureSettings = "tnum", textDirection = TextDirection.ContentOrLtr),
                maxLines = 1,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.weight(1f))
        // One capsule holds the actions, like a toolbar: no circles crowding each other.
        Row(
            Modifier
                .glass(CircleShape, EssageTheme.colors)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val size = 42.dp
            val reply = actions.onReply
            if (count == 1 && reply != null) {
                MessageGlyphButton(type = MessageGlyph.Reply, label = stringResource(R.string.conv_reply), onClick = reply, size = size, bordered = false)
            }
            GlyphButton(type = GlyphType.Copy, label = stringResource(R.string.conv_copy), onClick = actions.onCopy, size = size, bordered = false)
            MessageGlyphButton(type = MessageGlyph.Forward, label = stringResource(R.string.conv_forward), onClick = actions.onForward, size = size, bordered = false)
            GlyphButton(type = GlyphType.Share, label = stringResource(R.string.conv_share), onClick = actions.onShare, size = size, bordered = false)
            MessageGlyphButton(
                type = if (allStarred) MessageGlyph.StarFilled else MessageGlyph.Star,
                label = stringResource(if (allStarred) R.string.conv_unstar else R.string.conv_star),
                onClick = actions.onStar,
                size = size,
                bordered = false,
            )
            GlyphButton(type = GlyphType.Trash, label = stringResource(R.string.conv_delete), onClick = actions.onDelete, size = size, bordered = false)
            if (count == 1) {
                MessageGlyphButton(type = MessageGlyph.Info, label = stringResource(R.string.conv_details), onClick = actions.onDetails, size = size, bordered = false)
            }
        }
    }
}

/**
 * [SelectionTopBar] sliding over the conversation header while [selection] is active. The last
 * count stays on screen while the bar slides away.
 */
@Composable
internal fun SelectionBarOverlay(
    selection: MessageSelection,
    starredKeys: Set<String>,
    actions: SelectionActions,
    modifier: Modifier = Modifier,
) {
    val reduced = EssageTheme.reducedMotion
    AnimatedVisibility(
        visible = selection.isActive,
        enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
            slideInVertically(EssageMotion.standard<IntOffset>().orSnap(reduced)) { -it / 3 },
        exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
            slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { -it / 3 },
        modifier = modifier,
    ) {
        val count = remember { mutableIntStateOf(1) }
        if (selection.count > 0) count.intValue = selection.count
        val allStarred = selection.keys.isNotEmpty() && selection.keys.all { it in starredKeys }
        SelectionTopBar(
            count = count.intValue,
            allStarred = allStarred,
            actions = actions,
            // Taps between the buttons must not reach the header underneath.
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
        )
    }
}

/**
 * The round check beside a selected bubble: an outlined ring that fills on a bouncy spring, the
 * tick drawing itself in as it does. Only shown in selection mode.
 */
@Composable
internal fun SelectionCheck(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val fill = remember { Animatable(if (selected) 1f else 0f) }
    LaunchedEffect(selected) {
        fill.animateTo(if (selected) 1f else 0f, EssageMotion.bouncy<Float>().orSnap(reduced))
    }
    Box(
        modifier
            .size(22.dp)
            .graphicsLayer {
                val s = 0.86f + 0.14f * fill.value.coerceIn(0f, 1.2f)
                scaleX = s
                scaleY = s
            }
            .background(colors.content.copy(alpha = 0.06f), RoundedCornerShape(50))
            .gradientBorder(1.5.dp, Brush.verticalGradient(listOf(colors.contentMuted, colors.line)), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .graphicsLayer {
                    alpha = fill.value.coerceIn(0f, 1f)
                    val s = fill.value.coerceIn(0f, 1.2f)
                    scaleX = s
                    scaleY = s
                }
                .background(colors.brand, RoundedCornerShape(50)),
            contentAlignment = Alignment.Center,
        ) {
            com.essage.core.designsystem.component.Glyph(
                type = GlyphType.Check,
                size = 14.dp,
                color = colors.onAccent,
            )
        }
    }
}

/** Confirms deleting the selected messages. */
@Composable
internal fun DeleteMessagesDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = if (count == 1) stringResource(R.string.conv_delete_one_title) else pluralStringResource(R.plurals.conv_delete_many_title, count, count),
        message = stringResource(if (count == 1) R.string.conv_delete_one_message else R.string.conv_delete_many_message),
        confirmLabel = stringResource(R.string.conv_delete),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/** The details sheet: a card that rises from the bottom edge over a scrim. */
@Composable
internal fun MessageDetailsSheet(rows: List<DetailRow>, preview: String?, loading: Boolean, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val reduced = EssageTheme.reducedMotion
        val rise = remember { Animatable(if (reduced) 1f else 0f) }
        LaunchedEffect(Unit) { rise.animateTo(1f, EssageMotion.standard()) }
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            MessageDetailsCard(
                rows = rows,
                preview = preview,
                loading = loading,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(EssageTheme.spacing.s)
                    .graphicsLayer {
                        translationY = (1f - rise.value) * 120.dp.toPx()
                        alpha = (0.4f + 0.6f * rise.value).coerceIn(0f, 1f)
                    }
                    // Taps on the card itself don't dismiss.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            )
        }
    }
}

/** The details card itself, without the dialog, so it can be drawn anywhere (and screenshot). */
@Composable
internal fun MessageDetailsCard(rows: List<DetailRow>, preview: String?, loading: Boolean, modifier: Modifier = Modifier) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val shape = RoundedCornerShape(28.dp)
    Block(
        modifier = modifier
            .fillMaxWidth()
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.glassBorder)), shape),
        fill = if (colors.isDark) colors.surfaceRaised else colors.surface,
        border = null,
        shape = shape,
        elevated = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(spacing.sheetPadding),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .background(colors.line, RoundedCornerShape(50)),
            )
            Text(stringResource(R.string.conv_message_details), style = type.title, modifier = Modifier.semantics { heading() })
            if (!preview.isNullOrBlank()) {
                Text(
                    text = rememberPersianText(preview),
                    style = type.body.copy(textDirection = directionOf(preview)),
                    color = colors.contentMuted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(colors.content.copy(alpha = if (colors.isDark) 0.04f else 0.03f), RoundedCornerShape(18.dp))
                    .padding(horizontal = spacing.l, vertical = spacing.s),
            ) {
                rows.forEachIndexed { index, row ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(colors.lineSubtle),
                        )
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = spacing.s + spacing.xxs),
                        horizontalArrangement = Arrangement.spacedBy(spacing.l),
                    ) {
                        Text(
                            text = row.label,
                            style = type.label.copy(fontFamily = type.fonts.medium, fontWeight = FontWeight.Medium),
                            color = colors.contentMuted,
                            modifier = Modifier.width(88.dp),
                        )
                        Text(
                            text = row.value,
                            // Numbers and dates keep their order in a right-to-left UI.
                            style = type.label.copy(textDirection = TextDirection.ContentOrLtr),
                            color = colors.content,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                if (loading) {
                    Text(
                        stringResource(R.string.conv_reading_details),
                        style = type.caption,
                        color = colors.contentMuted,
                        modifier = Modifier.padding(vertical = spacing.s),
                    )
                }
            }
        }
    }
}

/** The small star under a starred bubble, popping in on a spring. */
@Composable
internal fun StarMark(modifier: Modifier = Modifier) {
    val reduced = EssageTheme.reducedMotion
    val pop = remember { Animatable(if (reduced) 1f else 0.4f) }
    LaunchedEffect(Unit) { pop.animateTo(1f, EssageMotion.bouncy()) }
    com.essage.app.ui.MessageGlyphIcon(
        type = MessageGlyph.StarFilled,
        size = 12.dp,
        color = EssageTheme.colors.contentMuted,
        modifier = modifier.graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
        },
    )
}
