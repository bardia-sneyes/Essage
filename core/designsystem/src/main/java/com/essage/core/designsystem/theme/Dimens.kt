package com.essage.core.designsystem.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 4dp grid, plus named roles. Layouts reach for a role first ([gutter], [cardPadding], [chipH]...)
 * so every screen spaces the same thing the same way; the raw steps are for gaps inside a part.
 */
@Immutable
data class EssageSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    val xxxl: Dp = 48.dp,

    /** Side gutter of every screen: cards, fields, bubbles, bars and chip rows start here. */
    val gutter: Dp = 16.dp,
    /** Where free text at screen level starts (large titles, card labels, unboxed rows): a step in from [gutter]. */
    val textInset: Dp = 20.dp,
    /** Inside a card, sheet panel or notice: content never comes closer to its edge than this. */
    val cardPadding: Dp = 16.dp,
    /** Top and bottom of a list row. */
    val rowV: Dp = 12.dp,
    /** Inside chips, pills and tags. */
    val chipH: Dp = 14.dp,
    val chipV: Dp = 7.dp,
    /** Between neighboring chips, both ways. */
    val chipGap: Dp = 8.dp,
    /** Inside a message bubble. */
    val bubbleH: Dp = 14.dp,
    val bubbleV: Dp = 10.dp,
    /** Between sections of a screen (a card and the next label). */
    val sectionGap: Dp = 24.dp,
    /** Inside a bottom sheet, sides and top; the bottom adds the navigation bar. */
    val sheetPadding: Dp = 20.dp,
    val sheetBottom: Dp = 24.dp,
)

/**
 * Line weights. Structure comes from hairlines, translucency and soft light, so strokes stay thin.
 * [shadowOffset] is kept for older layouts and is zero: nothing casts a hard shadow any more.
 */
@Immutable
data class EssageStroke(
    val hairline: Dp = 1.dp,
    val regular: Dp = 1.dp,
    val heavy: Dp = 2.dp,
    val shadowOffset: Dp = 0.dp,
)

/** Corner radii: soft and large. Interactive things are pills or circles. */
@Immutable
data class EssageShapes(
    val xs: Shape = RoundedCornerShape(8.dp),
    val s: Shape = RoundedCornerShape(12.dp),
    val m: Shape = RoundedCornerShape(16.dp),
    val l: Shape = RoundedCornerShape(20.dp),
    val xl: Shape = RoundedCornerShape(28.dp),
    val pill: Shape = RoundedCornerShape(percent = 50),
    val circle: Shape = CircleShape,
) {
    companion object {
        val XsRadius = 8.dp
        val SRadius = 12.dp
        val MRadius = 16.dp
        val LRadius = 20.dp
        val XlRadius = 28.dp

        /** Bubble corners: [BubbleRadius] outside a run, [BubbleJoin] where two bubbles of a run meet. */
        val BubbleRadius = 22.dp
        val BubbleJoin = 6.dp
    }
}

/**
 * Soft, layered depth. Each level is a blur radius and a drop for [glow]/[softShadow]: light
 * that spreads, never a hard offset.
 */
@Immutable
data class EssageElevation(
    val low: ShadowSpec = ShadowSpec(radius = 12.dp, offsetY = 4.dp, alpha = 0.18f),
    val mid: ShadowSpec = ShadowSpec(radius = 24.dp, offsetY = 10.dp, alpha = 0.24f),
    val high: ShadowSpec = ShadowSpec(radius = 40.dp, offsetY = 18.dp, alpha = 0.32f),
    /** Colored halo under brand fills. */
    val glow: ShadowSpec = ShadowSpec(radius = 22.dp, offsetY = 8.dp, alpha = 0.45f),
)

@Immutable
data class ShadowSpec(val radius: Dp, val offsetY: Dp, val alpha: Float)
