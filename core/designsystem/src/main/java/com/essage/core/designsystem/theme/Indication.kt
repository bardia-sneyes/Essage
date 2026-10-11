package com.essage.core.designsystem.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Press feedback without a ripple: whatever is pressed sinks a little on a spring (to 0.96 for a
 * button; wide rows shrink by the same few pixels, so they don't lurch) under a soft rounded tint,
 * and springs back when the finger lifts, interruptible either way. Keyboard focus draws a
 * rounded accent ring.
 */
internal object SoftPressIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = SoftPressNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === this

    override fun hashCode(): Int = System.identityHashCode(this)
}

private class SoftPressNode(
    private val interactionSource: InteractionSource,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var presses = 0
    private var focused = false
    private val progress = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                }
                val reduced = currentValueOf(LocalReducedMotion)
                val target = if (presses > 0) 1f else 0f
                launch {
                    progress.animateTo(
                        target,
                        if (reduced) snap() else EssageMotion.snappy(),
                    ) { invalidateDraw() }
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        val p = progress.value
        val colors = currentValueOf(LocalEssageColors)
        val radius = minOf(size.minDimension / 2f, 16.dp.toPx())
        if (p > 0f) {
            // Shrink by at most ~8dp overall, and never past PRESS_SCALE.
            val maxShrink = 8.dp.toPx() / size.width.coerceAtLeast(1f)
            val shrink = minOf(1f - EssageMotion.PRESS_SCALE, maxShrink) * p
            scale(1f - shrink) {
                this@draw.drawContent()
                drawRoundRect(
                    color = colors.content.copy(alpha = PRESS_ALPHA * p),
                    cornerRadius = CornerRadius(radius),
                )
            }
        } else {
            drawContent()
        }
        if (focused) {
            val width = 2.dp.toPx()
            drawRoundRect(
                color = colors.accentText,
                topLeft = Offset(width / 2, width / 2),
                size = Size(size.width - width, size.height - width),
                cornerRadius = CornerRadius(radius),
                style = Stroke(width),
            )
        }
    }

    private companion object {
        const val PRESS_ALPHA = 0.06f
    }
}
