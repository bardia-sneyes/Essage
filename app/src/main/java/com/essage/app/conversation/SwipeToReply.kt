package com.essage.app.conversation

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphIcon
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.launch

/** How far a bubble travels before letting go replies. */
private val TRIGGER = 56.dp

/** The furthest a bubble follows the finger. */
private val MAX_TRAVEL = 88.dp

/**
 * Drag a bubble toward the end edge to reply to it: a reply mark grows in behind it, a tick of
 * haptics says letting go will reply, and the bubble springs back. [enabled] off (while picking
 * messages) leaves drags alone without rebuilding [content].
 */
@Composable
internal fun SwipeToReply(
    enabled: Boolean,
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val trigger = with(density) { TRIGGER.toPx() }
    val max = with(density) { MAX_TRAVEL.toPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val reduced = EssageTheme.reducedMotion
    val colors = EssageTheme.colors
    val haptics = rememberEssageHaptics()
    val scope = rememberCoroutineScope()
    val offset = remember { Animatable(0f) }
    // The gesture below outlives recompositions: it must call the latest callback, not the first.
    val currentOnReply by rememberUpdatedState(onReply)
    Box(
        modifier
            .fillMaxWidth()
            .pointerInput(enabled, rtl, reduced) {
                if (!enabled) return@pointerInput
                var travel = 0f
                var armed = false
                fun release(reply: Boolean) {
                    if (reply) currentOnReply()
                    travel = 0f
                    armed = false
                    scope.launch { offset.animateTo(0f, EssageMotion.bouncy<Float>().orSnap(reduced)) }
                }
                detectHorizontalDragGestures(
                    onDragEnd = { release(armed) },
                    onDragCancel = { release(false) },
                ) { change, dragAmount ->
                    travel = (travel + if (rtl) -dragAmount else dragAmount).coerceAtLeast(0f)
                    // Follows the finger, then tightens toward the end of its travel.
                    val shown = (minOf(travel, trigger) + (travel - trigger).coerceAtLeast(0f) * 0.35f).coerceAtMost(max)
                    change.consume()
                    scope.launch { offset.snapTo(shown) }
                    val now = shown >= trigger
                    if (now && !armed) haptics.tick()
                    armed = now
                }
            },
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = EssageTheme.spacing.s)
                .graphicsLayer {
                    val p = (offset.value / trigger).coerceIn(0f, 1f)
                    alpha = p
                    val s = 0.5f + 0.5f * p
                    scaleX = s
                    scaleY = s
                }
                .size(32.dp)
                .glass(CircleShape, colors),
            contentAlignment = Alignment.Center,
        ) {
            MessageGlyphIcon(MessageGlyph.Reply, size = 16.dp, color = colors.content)
        }
        Box(Modifier.graphicsLayer { translationX = if (rtl) -offset.value else offset.value }) {
            content()
        }
    }
}
