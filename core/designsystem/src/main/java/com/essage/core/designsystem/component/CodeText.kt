package com.essage.core.designsystem.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme
import kotlinx.coroutines.delay

/** How many digits scroll past before each one lands. */
private const val ROLL_STEPS = 4

/** Delay between neighbouring digits starting their roll. */
const val CODE_ROLL_STAGGER_MILLIS = 70L

/**
 * A one-time code set large in tabular figures. Each digit rolls into place like a slot-machine
 * reel, a few digits scrolling up past the window before it settles on a soft spring, staggered
 * left to right. A new code rolls again. Six- and eight-digit codes get a gap in the middle so
 * they read in two halves. [play] false (or reduced motion) shows it settled.
 */
@Composable
fun CodeText(
    code: String,
    modifier: Modifier = Modifier,
    style: TextStyle = EssageTheme.typography.code,
    color: Color = EssageTheme.colors.content,
    play: Boolean = true,
    /** Wait this long before the first digit starts rolling (e.g. for a card to land first). */
    delayMillis: Long = 0L,
) {
    val reduced = EssageTheme.reducedMotion
    val density = LocalDensity.current
    val cellHeight: Dp = with(density) { style.lineHeight.toDp() }
    val split = if (code.length == 6 || code.length == 8) code.length / 2 else -1
    // A code reads left to right in every language: in a right-to-left (Persian) layout the Row
    // would otherwise put the first digit on the right and show 123456 as 654 321.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = modifier.semantics { contentDescription = code.toCharArray().joinToString(" ") },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            code.forEachIndexed { index, char ->
                if (index == split) Spacer(Modifier.width(cellHeight * 0.28f))
                RollingChar(
                    char = char,
                    index = index,
                    style = style,
                    color = color,
                    cellHeight = cellHeight,
                    play = play && !reduced,
                    delayMillis = delayMillis,
                )
            }
        }
    }
}

/**
 * An amount that rolls into place the way [CodeText] does: one line, left to right in every
 * language, without a code's gaps. Says nothing to a screen reader; give the whole amount around it.
 */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = EssageTheme.colors.content, delayMillis: Long = 0L) {
    val reduced = EssageTheme.reducedMotion
    val cellHeight: Dp = with(LocalDensity.current) { style.lineHeight.toDp() }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            text.forEachIndexed { index, char -> RollingChar(char, index, style, color, cellHeight, play = !reduced, delayMillis = delayMillis) }
        }
    }
}

@Composable
private fun RollingChar(
    char: Char,
    index: Int,
    style: TextStyle,
    color: Color,
    cellHeight: Dp,
    play: Boolean,
    delayMillis: Long,
) {
    val roll = remember(char) { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(roll) {
        if (roll.value < 1f) {
            delay(delayMillis + CODE_ROLL_STAGGER_MILLIS * index)
            roll.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 140f + index * 6f))
        }
    }
    val reel = remember(char) { reelFor(char) }
    Box(
        Modifier
            .height(cellHeight)
            .clipToBounds()
            .clearAndSetSemantics { },
    ) {
        Column(
            Modifier
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .graphicsLayer {
                    val p = roll.value
                    // Reel top to bottom: the earlier digits, then the target at the bottom.
                    translationY = -(reel.size - 1) * cellHeight.toPx() * p
                    alpha = (0.25f + 0.75f * p).coerceIn(0f, 1f)
                },
        ) {
            reel.forEachIndexed { i, c ->
                Text(
                    text = c.toString(),
                    style = style,
                    color = if (i == reel.lastIndex) color else color.copy(alpha = 0.55f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.height(cellHeight),
                )
            }
        }
    }
}

/** The digits a reel scrolls past, ending on [target]. Letters just slide in from below. */
private fun reelFor(target: Char): List<Char> {
    if (!target.isDigit()) return listOf(' ', target)
    val zero = if (target in '۰'..'۹') '۰' else '0'
    val d = target - zero
    return (ROLL_STEPS downTo 0).map { step -> zero + Math.floorMod(d - step - 3, 10) }.dropLast(1) + target
}
