package com.essage.core.designsystem.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme

/**
 * A screen with nothing to show: a big statement, a mono explanation and an optional action.
 * Left-aligned and top-weighted, like a poster, never a centered grey icon.
 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    eyebrow: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    val spacing = EssageTheme.spacing
    Column(
        modifier
            .fillMaxWidth()
            .padding(spacing.l),
        verticalArrangement = Arrangement.spacedBy(spacing.l),
    ) {
        Spacer(Modifier.height(spacing.xxl))
        if (eyebrow != null) {
            Text(eyebrow.uppercase(), style = EssageTheme.typography.label, color = EssageTheme.colors.accentText)
        }
        Text(text = title, style = EssageTheme.typography.display)
        if (detail != null) {
            Text(detail.uppercase(), style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
        }
        action?.invoke()
    }
}

/**
 * Indeterminate progress: a hard block shuttling along a track. Static with animations removed.
 * The position is read in the draw phase only, so it never recomposes anything.
 */
@Composable
fun LoadingBar(modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val track = colors.lineSubtle
    val block = colors.accent
    val barModifier = modifier
        .fillMaxWidth()
        .height(EssageTheme.stroke.heavy)
        .semantics { contentDescription = "Loading" }
    if (reduced) {
        Box(
            barModifier.drawBehind {
                drawRect(track)
                drawRect(block, size = Size(size.width / 3, size.height))
            },
        )
        return
    }
    val transition = rememberInfiniteTransition(label = "loading")
    val position by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing), RepeatMode.Restart),
        label = "loadingPosition",
    )
    Box(
        barModifier.drawBehind {
            drawRect(track)
            val width = size.width / 3
            val x = -width + (size.width + width) * position
            drawRect(block, topLeft = Offset(x, 0f), size = Size(width, size.height))
        },
    )
}

/**
 * Placeholder rows shaped like inbox rows, drawn while the first query runs.
 * Static on purpose: they are on screen for a few frames and must cost nothing.
 */
@Composable
fun SkeletonRows(
    modifier: Modifier = Modifier,
    count: Int = 6,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Column(modifier.clearAndSetSemantics { }) {
        repeat(count) { index ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.l, vertical = spacing.m),
                horizontalArrangement = Arrangement.spacedBy(spacing.m),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(colors.surfaceRaised)
                        .border(EssageTheme.stroke.regular, colors.lineSubtle),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                    // Varying widths so the block reads as text, not as a table.
                    Box(
                        Modifier
                            .fillMaxWidth(0.35f + (index % 3) * 0.12f)
                            .height(14.dp)
                            .background(colors.surfaceRaised),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth(0.6f + (index % 2) * 0.25f)
                            .height(12.dp)
                            .background(colors.surfaceRaised),
                    )
                }
            }
            HairlineRule()
        }
    }
}
