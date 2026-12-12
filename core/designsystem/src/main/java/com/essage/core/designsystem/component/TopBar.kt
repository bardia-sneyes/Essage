package com.essage.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.R
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/** A large tight-tracked title with actions on the right. Sits under the status bar (edge to edge). */
@Composable
fun EssageTopBar(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = spacing.textInset, end = spacing.gutter, top = spacing.m, bottom = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = EssageTheme.typography.headline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        actions()
    }
}

/**
 * A bar that floats over scrolling content. Transparent at rest; as [collapse] goes 0 -> 1 (the
 * large title scrolling away) it frosts into glass with a hairline, and the compact [title]
 * glides in, centered. [titleAlpha] fades that title away when a slot needs its room. Both are read
 * in the draw phase only. A changed [title] rolls over. While it shows, a tap on it calls
 * [onTitleClick], which takes the content back to its top.
 */
@Composable
fun GlassTopBar(
    title: String,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    /** How frosted the bar is, when that is not up to [collapse]: a title that always shows, say. */
    frost: () -> Float = collapse,
    titleAlpha: () -> Float = { 1f },
    onTitleClick: (() -> Unit)? = null,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    val line = EssageTheme.colors.lineSubtle
    var navWidth by remember { mutableIntStateOf(0) }
    var actionsWidth by remember { mutableIntStateOf(0) }
    // Equal on both sides so the title stays centred, yet never runs under either slot.
    val slotWidth = with(LocalDensity.current) { maxOf(navWidth, actionsWidth).toDp() }
    val reduced = EssageTheme.reducedMotion
    // Faded out it must let touches through: what it made room for lies under it.
    val collapsed by rememberUpdatedState(collapse)
    val visibility by rememberUpdatedState(titleAlpha)
    val titleShown by remember { derivedStateOf { collapsed() > 0.95f && visibility() > 0.95f } }
    Box(modifier.fillMaxWidth()) {
        GlassSurface(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = frost().coerceIn(0f, 1f) }
                .drawBehind {
                    drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                },
            shape = RectangleShape,
            backdrop = backdrop,
            border = false,
        ) {}
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 60.dp)
                .padding(horizontal = spacing.gutter),
        ) {
            // The slots are measured so the centred title can be kept clear of them.
            Row(
                Modifier
                    .align(Alignment.CenterStart)
                    .onSizeChanged { navWidth = it.width },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                navigation?.invoke()
            }
            Row(
                Modifier
                    .align(Alignment.CenterEnd)
                    .onSizeChanged { actionsWidth = it.width },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                actions()
            }
            AnimatedContent(
                targetState = title,
                contentAlignment = Alignment.Center,
                transitionSpec = { roll(up = true, reduced = reduced) },
                label = "barTitle",
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = slotWidth)
                    .graphicsLayer {
                        val c = ((collapse() - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        alpha = c * titleAlpha().coerceIn(0f, 1f)
                        translationY = (1f - c) * 10.dp.toPx()
                    }
                    .then(if (onTitleClick != null && titleShown) Modifier.titleClick(onTitleClick) else Modifier)
                    // Air between the title and the slots, which a tap may hit too.
                    .padding(horizontal = spacing.s),
            ) { text ->
                Text(
                    text = text,
                    style = EssageTheme.typography.bodyStrong.copy(fontSize = EssageTheme.typography.bodyStrong.fontSize * 1.06f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The bar's title as a button: no ripple, it gives a little under the finger. */
@Composable
private fun Modifier.titleClick(onClick: () -> Unit): Modifier {
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) EssageMotion.PRESS_SCALE else 1f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(EssageTheme.reducedMotion),
        label = "titlePress",
    )
    return this
        .clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Button,
            onClickLabel = stringResource(R.string.ds_back_to_top),
        ) {
            haptics.tick()
            onClick()
        }
        .heightIn(min = 48.dp)
        .wrapContentHeight()
        .graphicsLayer {
            scaleX = press
            scaleY = press
        }
}

/**
 * The large title that scrolls with content and hands over to a [GlassTopBar]: it shrinks a
 * little toward its leading edge and fades as [collapse] grows, a soft parallax. [subtitle] is a
 * muted line under it, which rolls over when it changes.
 */
@Composable
fun LargeTitle(
    title: String,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val spacing = EssageTheme.spacing
    // The origin is physical, so in RTL the leading edge is the right one.
    val originX = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else 0f
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                val c = collapse().coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(originX, 1f)
                val s = 1f - 0.12f * c
                scaleX = s
                scaleY = s
                alpha = 1f - c
                translationY = c * 12.dp.toPx()
            }
            .padding(horizontal = spacing.textInset),
    ) {
        Text(
            text = title,
            style = EssageTheme.typography.display.let { display ->
                // Tight tracking pulls Persian letters apart (the script is joined, not spaced), and the
                // measured width then comes up short, breaking the title's last letter off onto a cut line.
                if (title.any { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.ARABIC }) display.copy(letterSpacing = 0.sp) else display
            },
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Spacer(Modifier.height(spacing.xxs))
            val reduced = EssageTheme.reducedMotion
            AnimatedContent(targetState = subtitle, transitionSpec = { roll(up = true, reduced = reduced) }, label = "subtitle") { line ->
                Text(line, style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
            }
        }
    }
}

/**
 * Section header, e.g. "Type", in small muted text. [index] adds a quiet leading number;
 * [trailing] is a note flush right, such as a count.
 */
@Composable
fun SectionHeader(
    index: Int?,
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = spacing.m, bottom = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text(
                text = localDigits(index.toString().padStart(2, '0')),
                style = EssageTheme.typography.label,
                color = colors.accentText,
            )
        }
        Text(
            text = title,
            style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
            color = colors.contentMuted,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = EssageTheme.typography.caption,
                color = colors.contentMuted,
            )
        }
    }
}
