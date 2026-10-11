package com.essage.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlin.math.roundToInt

enum class EssageButtonStyle { Solid, Accent, Outline }

/**
 * A slab with a hard offset shadow. Pressing pushes the slab down onto its shadow on a spring,
 * so it reacts instantly and can be released mid-way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EssageButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: EssageButtonStyle = EssageButtonStyle.Solid,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    /** False when the caller plays a more specific haptic itself (e.g. confirm on send). */
    pressHaptic: Boolean = true,
    /** A secondary action on long-press (e.g. schedule instead of send); [onLongClickLabel] names it. */
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val colors = EssageTheme.colors
    val stroke = EssageTheme.stroke
    val spacing = EssageTheme.spacing
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = EssageMotion.snappy(),
        label = "press",
    )

    val face = when (style) {
        EssageButtonStyle.Solid -> colors.content
        EssageButtonStyle.Accent -> colors.accent
        EssageButtonStyle.Outline -> colors.background
    }
    val onFace = when (style) {
        EssageButtonStyle.Solid -> colors.background
        EssageButtonStyle.Accent -> colors.onAccent
        EssageButtonStyle.Outline -> colors.content
    }
    // A solid button's face is the line color, so its shadow takes the accent to stay visible.
    val shadow = if (style == EssageButtonStyle.Solid) colors.accent else colors.line

    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.4f)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptics.longPress()
                        action()
                    }
                },
            ) {
                if (pressHaptic) haptics.press()
                onClick()
            }
            .drawBehind {
                if (enabled) {
                    val o = stroke.shadowOffset.toPx()
                    drawRect(shadow, topLeft = Offset(o, o), size = Size(size.width - o, size.height - o))
                }
            }
            .padding(end = stroke.shadowOffset, bottom = stroke.shadowOffset),
        // A caller-given width (fillMaxWidth) stretches the face too, not only the shadow.
        propagateMinConstraints = true,
    ) {
        Row(
            modifier = Modifier
                .offset {
                    val o = (stroke.shadowOffset.toPx() * press).roundToInt()
                    IntOffset(o, o)
                }
                .background(face)
                .border(stroke.regular, colors.line)
                .padding(horizontal = spacing.xl, vertical = spacing.l),
            horizontalArrangement = Arrangement.spacedBy(spacing.s, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            Text(
                text = text.uppercase(),
                style = EssageTheme.typography.label.copy(fontSize = 14.sp),
                color = onFace,
            )
        }
    }
}
