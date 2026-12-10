package com.essage.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

enum class SwipeTone { Neutral, Accent, Danger }

/**
 * One thing a row does when swiped far enough. [dismisses] slides the row out of the list before
 * [onSwipe] runs (delete, archive); otherwise it springs back into place (mark read, pin).
 * The same actions are offered to screen readers as custom actions.
 */
@Immutable
class SwipeAction(
    val label: String,
    val glyph: GlyphType,
    val onSwipe: () -> Unit,
    val tone: SwipeTone = SwipeTone.Neutral,
    val dismisses: Boolean = false,
)

@Stable
private class SwipeState {
    /** Logical offset: positive reveals the start action, negative the end action. */
    var offset by mutableFloatStateOf(0f)
    var armed by mutableStateOf(false)
    var settle: Job? = null
}

/**
 * Physics-based swipe actions. The row follows the finger 1:1; the action panel behind it lights
 * up with a threshold haptic once letting go would act. On release a fling counts as far as its
 * momentum would carry, and every settle is a spring that starts from the finger's speed and can
 * be grabbed again mid-flight.
 *
 * [startAction] sits under the leading edge (revealed by dragging toward the end), [endAction]
 * under the trailing edge. A missing action leaves that direction with a stiff rubber band.
 */
@Composable
fun SwipeActionsBox(
    modifier: Modifier = Modifier,
    startAction: SwipeAction? = null,
    endAction: SwipeAction? = null,
    enabled: Boolean = true,
    contentBackground: Color = EssageTheme.colors.background,
    content: @Composable () -> Unit,
) {
    val state = remember { SwipeState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberEssageHaptics()
    val reduced = EssageTheme.reducedMotion
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val decay = rememberSplineBasedDecay<Float>()
    var width by remember { mutableIntStateOf(0) }
    val minThreshold = with(density) { 72.dp.toPx() }
    val threshold = maxOf(width * 0.3f, minThreshold)
    val bandLimit = with(density) { 24.dp.toPx() }
    val start by rememberUpdatedState(startAction)
    val end by rememberUpdatedState(endAction)

    fun actionFor(offset: Float): SwipeAction? = when {
        offset > 0f -> start
        offset < 0f -> end
        else -> null
    }

    fun settleTo(target: Float, velocity: Float, then: (suspend () -> Unit)? = null) {
        state.settle?.cancel()
        state.settle = scope.launch {
            animate(
                initialValue = state.offset,
                targetValue = target,
                initialVelocity = velocity,
                animationSpec = EssageMotion.release<Float>().orSnap(reduced),
            ) { value, _ -> state.offset = value }
            then?.invoke()
        }
    }

    val dragState = rememberDraggableState { delta ->
        val next = state.offset + delta
        state.offset = if (actionFor(next) == null) {
            // Nothing that way: resist hard and stop after a few dp.
            (state.offset + delta * 0.2f).coerceIn(-bandLimit, bandLimit)
        } else {
            next.coerceIn(-width.toFloat(), width.toFloat())
        }
        val armed = actionFor(state.offset) != null && abs(state.offset) >= threshold
        if (armed != state.armed) {
            state.armed = armed
            if (armed) haptics.threshold() else haptics.thresholdRelease()
        }
    }

    val customActions = listOfNotNull(start, end).map { action ->
        CustomAccessibilityAction(action.label) {
            action.onSwipe()
            true
        }
    }

    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { width = it.width }
            .semantics { if (customActions.isNotEmpty()) this.customActions = customActions },
    ) {
        // Composition only cares which side is showing; the offset itself is read while drawing.
        val side by remember { derivedStateOf { sign(state.offset) } }
        val revealed = actionFor(side)
        if (revealed != null) {
            SwipePanel(
                action = revealed,
                armed = state.armed,
                atStart = side > 0f,
                modifier = Modifier.matchParentSize(),
            )
        }
        Box(
            Modifier
                .graphicsLayer { translationX = if (rtl) -state.offset else state.offset }
                // Opaque only while cut loose, so at rest the row shows whatever lies behind the list.
                .drawBehind { if (state.offset != 0f) drawRect(contentBackground) }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    enabled = enabled && (startAction != null || endAction != null),
                    reverseDirection = rtl,
                    onDragStarted = {
                        state.settle?.cancel()
                    },
                    // reverseDirection already flips deltas and velocity into logical direction.
                    onDragStopped = { velocity ->
                        val current = state.offset
                        val action = actionFor(current)
                        val projected = decay.calculateTargetValue(current, velocity)
                        val flungPast = sign(projected) == sign(current) && abs(projected) >= threshold
                        state.armed = false
                        if (action != null && (abs(current) >= threshold || flungPast)) {
                            haptics.confirm()
                            if (action.dismisses) {
                                settleTo(sign(current) * width, velocity) {
                                    action.onSwipe()
                                    // Normally the row has left the list by now and this never
                                    // runs; if it is still here (an instant undo), bring it back.
                                    delay(RETURN_DELAY_MILLIS)
                                    settleTo(0f, 0f)
                                }
                            } else {
                                action.onSwipe()
                                settleTo(0f, velocity)
                            }
                        } else {
                            settleTo(0f, velocity)
                        }
                    },
                ),
        ) {
            content()
        }
    }
}

private const val RETURN_DELAY_MILLIS = 700L

@Composable
private fun SwipePanel(
    action: SwipeAction,
    armed: Boolean,
    atStart: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val tone = when (action.tone) {
        SwipeTone.Neutral -> colors.contentMuted
        SwipeTone.Accent -> colors.accent
        SwipeTone.Danger -> colors.danger
    }
    // Faint while dragging, the full tone once letting go would act.
    val strength by animateFloatAsState(
        targetValue = if (armed) 1f else 0.18f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "swipeStrength",
    )
    val ink by animateColorAsState(
        // On the full tone: the role's own "on" color, so the label keeps 4.5:1 (white on coral doesn't).
        targetValue = if (armed) {
            when (action.tone) {
                SwipeTone.Accent -> colors.onAccent
                SwipeTone.Danger -> colors.onDanger
                SwipeTone.Neutral -> colors.background
            }
        } else {
            tone
        },
        animationSpec = EssageMotion.snappy<Color>().orSnap(reduced),
        label = "swipeInk",
    )
    // The icon pops when the action arms: a visual twin of the threshold haptic.
    val scale by animateFloatAsState(
        targetValue = if (armed) 1.18f else 0.9f,
        animationSpec = EssageMotion.bouncy<Float>().orSnap(reduced),
        label = "swipeScale",
    )
    val brand = colors.brand
    val useBrand = action.tone == SwipeTone.Accent
    Box(
        modifier.drawBehind {
            if (useBrand) drawRect(brand, alpha = strength) else drawRect(tone, alpha = strength)
        },
        contentAlignment = if (atStart) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .padding(horizontal = EssageTheme.spacing.xl),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
        ) {
            Glyph(
                type = action.glyph,
                color = ink,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
            )
            Text(action.label, style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold), color = ink)
        }
    }
}
