package com.essage.core.designsystem.component

import androidx.compose.ui.res.stringResource
import com.essage.core.designsystem.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import kotlinx.coroutines.delay

/**
 * A screen with nothing to show: a glowing brand orb holding [glyph], a headline, a muted line of
 * explanation and an optional action, centered. The orb breathes slowly unless motion is reduced.
 * [eyebrow] is a small accent line above the title.
 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    eyebrow: String? = null,
    glyph: GlyphType = GlyphType.Sparkle,
    action: (@Composable () -> Unit)? = null,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val breath = if (EssageTheme.reducedMotion) {
        remember { mutableFloatStateOf(0.5f) }
    } else {
        rememberInfiniteTransition(label = "orb").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2_800), RepeatMode.Reverse),
            label = "orbBreath",
        )
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.xl, vertical = spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(72.dp)
                    .graphicsLayer {
                        val s = 1f + 0.08f * breath.value
                        scaleX = s
                        scaleY = s
                    }
                    .glow(CircleShape, 36.dp, brush = colors.brand, alpha = if (colors.isDark) 0.28f else 0.35f, spread = 6.dp),
            )
            Box(
                Modifier
                    .size(72.dp)
                    .background(colors.brand, CircleShape)
                    .gradientBorder(1.dp, TopSheen, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(glyph, size = 30.dp, color = colors.onAccent)
            }
        }
        Spacer(Modifier.height(spacing.l))
        if (eyebrow != null) {
            Text(eyebrow, style = EssageTheme.typography.label, color = colors.accentText)
            Spacer(Modifier.height(spacing.s))
        }
        Text(
            text = title,
            style = EssageTheme.typography.headline,
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Spacer(Modifier.height(spacing.s))
            Text(
                detail,
                style = EssageTheme.typography.body.copy(fontSize = EssageTheme.typography.body.fontSize * 0.94f),
                color = colors.contentMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }
        if (action != null) {
            Spacer(Modifier.height(spacing.xl))
            action()
        }
    }
}

/**
 * Indeterminate progress: a soft brand-gradient comet gliding along a hairline track. Static with
 * animations removed. The position is read in the draw phase only.
 */
@Composable
fun LoadingBar(modifier: Modifier = Modifier, delayMillis: Long = PLACEHOLDER_DELAY_MILLIS) {
    val appear = rememberLateAppearance(delayMillis)
    if (appear.value == 0f) return
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val track = colors.lineSubtle
    val glow = colors.glowColors
    val loadingLabel = stringResource(R.string.ds_loading)
    val barModifier = modifier
        .graphicsLayer { alpha = appear.value }
        .fillMaxWidth()
        .height(2.dp)
        // The sweep starts and ends outside the track: keep it inside, off the container's edge.
        .clip(RoundedCornerShape(50))
        .semantics {
            contentDescription = loadingLabel
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        }
    val position = if (reduced) {
        remember { mutableFloatStateOf(0.5f) }
    } else {
        rememberInfiniteTransition(label = "loading").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 1_200, easing = LinearEasing), RepeatMode.Restart),
            label = "loadingPosition",
        )
    }
    Box(
        barModifier.drawBehind {
            drawRect(track)
            val width = size.width * 0.4f
            val x = -width + (size.width + width) * position.value
            drawRoundRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent) + glow + Color.Transparent,
                    startX = x,
                    endX = x + width,
                ),
                topLeft = Offset(x, 0f),
                size = Size(width, size.height),
                cornerRadius = CornerRadius(size.height),
            )
        },
    )
}

/**
 * How long a loading placeholder waits before it shows. Most loads finish sooner, and then the
 * screen goes straight from empty to content, like any native app, without a skeleton flash.
 */
const val PLACEHOLDER_DELAY_MILLIS = 600L

/** 0 until [delayMillis] passed, then fades to 1: for placeholders that only show on a slow load. */
@Composable
private fun rememberLateAppearance(delayMillis: Long): State<Float> {
    val alpha = remember { Animatable(if (delayMillis <= 0L) 1f else 0f) }
    LaunchedEffect(alpha) {
        if (alpha.value < 1f) {
            delay(delayMillis)
            alpha.animateTo(1f, EssageMotion.crossfade())
        }
    }
    return alpha.asState()
}

/**
 * Placeholder rows shaped like inbox rows, with a soft shimmer sweeping across them. They only
 * appear when loading takes longer than [delayMillis]; a quick load never shows them.
 */
@Composable
fun SkeletonRows(
    modifier: Modifier = Modifier,
    count: Int = 6,
    delayMillis: Long = PLACEHOLDER_DELAY_MILLIS,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val appear = rememberLateAppearance(delayMillis)
    if (appear.value == 0f) {
        // Nothing to draw yet (and no shimmer ticking): just hold the space.
        Box(modifier.fillMaxWidth())
        return
    }
    val shimmer = rememberShimmer()
    val base = colors.surfaceRaised
    val highlight = if (colors.isDark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.7f)
    val pill = RoundedCornerShape(50)
    Column(modifier.graphicsLayer { alpha = appear.value }.clearAndSetSemantics { }) {
        repeat(count) { index ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.textInset, vertical = spacing.rowV),
                horizontalArrangement = Arrangement.spacedBy(spacing.m + spacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The size of a real row's avatar, so nothing shifts when the list arrives.
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .shimmer(CircleShape, base, highlight) { shimmer.value },
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s + spacing.xxs)) {
                    // Varying widths so the block reads as text, not as a table.
                    Box(
                        Modifier
                            .fillMaxWidth(0.35f + (index % 3) * 0.12f)
                            .height(12.dp)
                            .shimmer(pill, base, highlight) { shimmer.value },
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.6f + (index % 2) * 0.25f)
                            .height(10.dp)
                            .shimmer(pill, base, highlight) { shimmer.value },
                    )
                }
            }
        }
    }
}
