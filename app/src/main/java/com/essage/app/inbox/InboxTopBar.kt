package com.essage.app.inbox

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.ui.BarSearchButton
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.rememberAskFirst
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * The inbox's glass bar. Once the search pill has scrolled away under it ([searchShown]), a round
 * search button rises into its leading corner; it opens search the way the pill does. While
 * anything is unread ([markAllShown]) it offers "Mark all read", which asks before it acts. While
 * there are [discounts], codes that may still work, a % button counts them and leads to them, until
 * the compact title needs its room. With [money], a wallet beside it leads to the Money screen.
 */
@Composable
internal fun InboxTopBar(
    title: String,
    collapse: () -> Float,
    backdrop: Backdrop?,
    searchShown: Boolean,
    markAllShown: Boolean,
    onTitleClick: () -> Unit,
    onOpenSearch: () -> Unit,
    onMarkAllRead: () -> Unit,
    onOpenSettings: () -> Unit,
    discounts: Int = 0,
    onOpenDiscounts: () -> Unit = {},
    money: Boolean = false,
    onOpenMoney: () -> Unit = {},
) {
    val reduced = EssageTheme.reducedMotion
    val markAll = rememberAskFirst()
    // The compact title starts to show a little further on.
    val collapsed by rememberUpdatedState(collapse)
    // On the way out the button keeps the number it had.
    val counted = remember { mutableIntStateOf(discounts) }
    if (discounts > 0) counted.intValue = discounts
    val atTop by remember { derivedStateOf { collapsed() < 0.5f } }
    // Not on the way out: the question leaves as it is, without turning back into the icon first.
    LaunchedEffect(markAllShown) { if (markAllShown) markAll.reset() }
    // The question needs the room the compact title sits in: out of its way quickly, back once it has gone.
    val asking = markAllShown && markAll.asking
    val titleAlpha by animateFloatAsState(
        targetValue = if (asking) 0f else 1f,
        animationSpec = if (asking) {
            tween<Float>(durationMillis = 90).orSnap(reduced)
        } else {
            tween<Float>(durationMillis = 260, delayMillis = 120, easing = EssageMotion.EaseOutQuint).orSnap(reduced)
        },
        label = "titleMakesWay",
    )
    // The pill shrinks away from the title. Origins are physical: in RTL the trailing edge is the left one.
    val trailing = TransformOrigin(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 1f, 0.5f)
    GlassTopBar(
        title = title,
        collapse = collapse,
        backdrop = backdrop,
        titleAlpha = { titleAlpha },
        onTitleClick = onTitleClick,
        navigation = {
            BarSearchButton(shown = searchShown, label = stringResource(R.string.inbox_search), onClick = onOpenSearch) { button ->
                // Stretches into the search screen's field, which shrinks back into it.
                SharedBounds(SharedKeys.SEARCH, enabled = searchShown) { shared -> button(shared) }
            }
        },
        actions = {
            AnimatedVisibility(
                visible = markAllShown,
                // Outside the fade and scale, whose layer would cut the pill to this width.
                modifier = Modifier.discRoom(EssageTheme.spacing.s, others = if (atTop && money && discounts > 0) 3 else 2),
                enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
                    scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.6f),
                exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
                    scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.6f, transformOrigin = trailing),
            ) {
                MarkAllReadButton(
                    asking = markAll.asking,
                    onClick = { markAll.tap(onMarkAllRead) },
                )
            }
            // One slot of the bar, so the gap between the two comes and goes along with the button.
            Row {
                BarExtra(visible = money && atTop) {
                    GlyphButton(type = GlyphType.Wallet, label = stringResource(R.string.money_title), onClick = onOpenMoney)
                }
                BarExtra(visible = discounts > 0 && atTop) {
                    GlyphButton(
                        type = GlyphType.Percent,
                        label = stringResource(R.string.discounts_button, localDigits(counted.intValue)),
                        onClick = onOpenDiscounts,
                        badge = counted.intValue,
                    )
                }
                GlyphButton(type = GlyphType.Settings, label = stringResource(R.string.inbox_settings), onClick = onOpenSettings)
            }
        },
    )
}

/** A button that is only there at the top of the list; its gap comes and goes along with it. */
@Composable
private fun RowScope.BarExtra(visible: Boolean, button: @Composable () -> Unit) {
    val reduced = EssageTheme.reducedMotion
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced), clip = false) +
            fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.6f),
        exit = shrinkHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced), clip = false) +
            fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.6f),
    ) {
        Box(Modifier.padding(end = EssageTheme.spacing.s)) { button() }
    }
}

/**
 * Takes no more room in the bar than the disc does, however wide the pill: the rest reaches toward
 * the middle of the bar, so nothing around it moves.
 */
private fun Modifier.discRoom(gap: Dp, others: Int) = layout { measurable, constraints ->
    val disc = TouchSize.roundToPx()
    // Clear of the [others]: settings, and search across the bar or, at the top, discounts and money.
    val room = constraints.maxWidth - (disc + gap.roundToPx()) * others
    val pill = measurable.measure(constraints.copy(minWidth = 0, maxWidth = room.coerceAtLeast(disc)))
    val width = minOf(disc, pill.width)
    layout(width, pill.height) { pill.placeRelative(width - pill.width, 0) }
}

/** A glass disc with the read mark that opens into a pill [asking] "Mark all as read?". */
@Composable
private fun MarkAllReadButton(asking: Boolean, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val shape = EssageTheme.shapes.pill
    val question = stringResource(R.string.inbox_mark_all_read_ask)
    val label = if (asking) question else stringResource(R.string.inbox_mark_all_read)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "markAllPress",
    )
    Box(
        Modifier
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                if (asking) haptics.confirm() else haptics.press()
                onClick()
            }
            .semantics {
                contentDescription = label
                if (asking) liveRegion = LiveRegionMode.Polite
            }
            .padding((TouchSize - DiscSize) / 2)
            .graphicsLayer {
                val s = 1f - (1f - if (asking) EssageMotion.PRESS_SCALE else EssageMotion.ICON_PRESS_SCALE) * press
                scaleX = s
                scaleY = s
            }
            .glass(shape, colors)
            .clip(shape),
    ) {
        AnimatedContent(
            targetState = asking,
            // Both faces keep to the trailing edge: the pill opens over the question, which holds still.
            contentAlignment = Alignment.CenterEnd,
            transitionSpec = {
                (
                    fadeIn(tween<Float>(durationMillis = 220, delayMillis = 110, easing = EssageMotion.EaseOutQuint).orSnap(reduced)) +
                        scaleIn(EssageMotion.standard<Float>().orSnap(reduced), initialScale = 0.85f)
                    ) togetherWith (
                    fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
                        scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.6f)
                    ) using SizeTransform(clip = false) { _, _ -> EssageMotion.standard<IntSize>().orSnap(reduced) }
            },
            label = "markAllRead",
        ) { asks ->
            if (asks) {
                Box(Modifier.defaultMinSize(minHeight = DiscSize).padding(horizontal = spacing.l), contentAlignment = Alignment.Center) {
                    Text(
                        text = question,
                        style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
                        color = colors.accentText,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Box(Modifier.size(DiscSize), contentAlignment = Alignment.Center) {
                    Glyph(type = GlyphType.Read, color = colors.content, size = 22.dp)
                }
            }
        }
    }
}

/** The disc as seen, and as touched: the same as [GlyphButton]'s. */
private val DiscSize = 44.dp
private val TouchSize = 48.dp
