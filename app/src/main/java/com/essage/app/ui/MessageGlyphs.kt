package com.essage.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import kotlin.math.cos
import kotlin.math.sin

/** Message actions the design system's glyph set doesn't cover, drawn on the same 24-unit grid. */
enum class MessageGlyph { Star, StarFilled, Forward, Info, Reply, Call, Person, Link, Lock, Edit }

@Composable
fun MessageGlyphIcon(
    type: MessageGlyph,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = EssageTheme.colors.content,
) {
    // Forward points along the reading direction, Reply against it.
    val mirrored = (type == MessageGlyph.Forward || type == MessageGlyph.Reply) && LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size).then(if (mirrored) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier)) {
        drawMessageGlyph(type, color)
    }
}

private fun DrawScope.drawMessageGlyph(type: MessageGlyph, color: Color) {
    val u = size.minDimension / 24f
    val stroke = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (type) {
        MessageGlyph.Star, MessageGlyph.StarFilled -> {
            val path = Path()
            val cx = 12f * u
            val cy = 12.6f * u
            for (i in 0 until 10) {
                val r = (if (i % 2 == 0) 9f else 4.1f) * u
                val angle = Math.toRadians(-90.0 + i * 36.0)
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            if (type == MessageGlyph.StarFilled) drawPath(path, color)
            drawPath(path, color, style = stroke)
        }
        MessageGlyph.Forward -> {
            val head = Path().apply {
                moveTo(14f * u, 5f * u)
                lineTo(20f * u, 11f * u)
                lineTo(14f * u, 17f * u)
            }
            drawPath(head, color, style = stroke)
            val shaft = Path().apply {
                moveTo(19.5f * u, 11f * u)
                lineTo(10f * u, 11f * u)
                quadraticTo(4f * u, 11f * u, 4f * u, 17f * u)
                lineTo(4f * u, 19f * u)
            }
            drawPath(shaft, color, style = stroke)
        }
        MessageGlyph.Info -> {
            drawCircle(color, 8.5f * u, Offset(12f * u, 12f * u), style = stroke)
            drawLine(color, Offset(12f * u, 11f * u), Offset(12f * u, 16.5f * u), stroke.width, StrokeCap.Round)
            drawCircle(color, 1.3f * u, Offset(12f * u, 7.8f * u))
        }
        MessageGlyph.Reply -> {
            val head = Path().apply {
                moveTo(10f * u, 5f * u)
                lineTo(4f * u, 11f * u)
                lineTo(10f * u, 17f * u)
            }
            drawPath(head, color, style = stroke)
            val shaft = Path().apply {
                moveTo(4.5f * u, 11f * u)
                lineTo(14f * u, 11f * u)
                quadraticTo(20f * u, 11f * u, 20f * u, 17f * u)
                lineTo(20f * u, 19f * u)
            }
            drawPath(shaft, color, style = stroke)
        }
        MessageGlyph.Call -> {
            val handset = Path().apply {
                moveTo(5.6f * u, 3.8f * u)
                lineTo(8.8f * u, 3.8f * u)
                lineTo(10.4f * u, 7.9f * u)
                lineTo(8.3f * u, 9.6f * u)
                quadraticTo(10f * u, 13.9f * u, 14.4f * u, 15.7f * u)
                lineTo(16.1f * u, 13.6f * u)
                lineTo(20.2f * u, 15.2f * u)
                lineTo(20.2f * u, 18.4f * u)
                quadraticTo(20.2f * u, 20.2f * u, 18.4f * u, 20.2f * u)
                quadraticTo(4.2f * u, 19.6f * u, 3.8f * u, 5.6f * u)
                quadraticTo(3.8f * u, 3.8f * u, 5.6f * u, 3.8f * u)
                close()
            }
            drawPath(handset, color, style = stroke)
        }
        MessageGlyph.Person -> {
            drawCircle(color, 3.7f * u, Offset(12f * u, 8.3f * u), style = stroke)
            val shoulders = Path().apply {
                moveTo(4.8f * u, 20f * u)
                quadraticTo(5.4f * u, 14.2f * u, 12f * u, 14.2f * u)
                quadraticTo(18.6f * u, 14.2f * u, 19.2f * u, 20f * u)
            }
            drawPath(shoulders, color, style = stroke)
        }
        MessageGlyph.Link -> {
            rotate(-45f, pivot = Offset(12f * u, 12f * u)) {
                drawRoundRect(color, Offset(2.6f * u, 9.2f * u), Size(10.4f * u, 5.6f * u), CornerRadius(2.8f * u), style = stroke)
                drawRoundRect(color, Offset(11f * u, 9.2f * u), Size(10.4f * u, 5.6f * u), CornerRadius(2.8f * u), style = stroke)
            }
        }
        MessageGlyph.Lock -> {
            drawRoundRect(color, Offset(5f * u, 10.5f * u), Size(14f * u, 10f * u), CornerRadius(2.6f * u), style = stroke)
            val shackle = Path().apply {
                moveTo(8.2f * u, 10.5f * u)
                lineTo(8.2f * u, 7.8f * u)
                cubicTo(8.2f * u, 2.9f * u, 15.8f * u, 2.9f * u, 15.8f * u, 7.8f * u)
                lineTo(15.8f * u, 10.5f * u)
            }
            drawPath(shackle, color, style = stroke)
            drawCircle(color, 1.4f * u, Offset(12f * u, 15.5f * u))
        }
        MessageGlyph.Edit -> {
            val pencil = Path().apply {
                moveTo(4.5f * u, 19.5f * u)
                lineTo(5.3f * u, 15.6f * u)
                lineTo(15.6f * u, 5.3f * u)
                quadraticTo(16.8f * u, 4.1f * u, 18f * u, 5.3f * u)
                lineTo(18.7f * u, 6f * u)
                quadraticTo(19.9f * u, 7.2f * u, 18.7f * u, 8.4f * u)
                lineTo(8.4f * u, 18.7f * u)
                close()
            }
            drawPath(pencil, color, style = stroke)
            drawLine(color, Offset(13.8f * u, 7.1f * u), Offset(16.9f * u, 10.2f * u), stroke.width, StrokeCap.Round)
        }
    }
}

/** A round glass hit target with a [MessageGlyph], matching the design system's GlyphButton. */
@Composable
fun MessageGlyphButton(
    type: MessageGlyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    bordered: Boolean = true,
) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "messageGlyphPress",
    )
    // The click area is outermost and at least the 48dp touch minimum; the visible disc stays [size].
    Box(
        modifier
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.press()
                onClick()
            }
            .semantics { contentDescription = label }
            .minimumInteractiveComponentSize()
            .size(size)
            .graphicsLayer {
                val s = 1f - (1f - EssageMotion.ICON_PRESS_SCALE) * press
                scaleX = s
                scaleY = s
            }
            .then(if (bordered) Modifier.glass(CircleShape, colors) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        MessageGlyphIcon(type, size = 22.dp, color = colors.content)
    }
}
