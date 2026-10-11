package com.essage.core.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 4dp grid. */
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
)

/**
 * Structure is drawn with visible strokes instead of shadows and rounded cards.
 * [shadowOffset] is the hard, unblurred offset block behind pressable elements.
 */
@Immutable
data class EssageStroke(
    val hairline: Dp = 1.dp,
    val regular: Dp = 2.dp,
    val heavy: Dp = 4.dp,
    val shadowOffset: Dp = 4.dp,
)
