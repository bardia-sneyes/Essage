package com.essage.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/** The handful of icons Essage needs, drawn as hard strokes on a 24-unit grid. */
enum class GlyphType { Plus, Back, Send, Settings, Close, Check, Image, Share }

@Composable
fun Glyph(
    type: GlyphType,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = 2.5f * u
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = stroke, cap = StrokeCap.Square)
        }
        fun knob(x: Float, y: Float) {
            drawRect(color, topLeft = Offset((x - 2.5f) * u, (y - 2.5f) * u), size = Size(5f * u, 5f * u))
        }
        when (type) {
            GlyphType.Plus -> {
                line(12f, 4f, 12f, 20f)
                line(4f, 12f, 20f, 12f)
            }
            GlyphType.Back -> {
                line(5f, 12f, 20f, 12f)
                line(11f, 6f, 5f, 12f)
                line(5f, 12f, 11f, 18f)
            }
            GlyphType.Send -> {
                line(4f, 12f, 19f, 12f)
                line(13f, 6f, 19f, 12f)
                line(19f, 12f, 13f, 18f)
            }
            GlyphType.Settings -> {
                line(4f, 6f, 20f, 6f)
                line(4f, 12f, 20f, 12f)
                line(4f, 18f, 20f, 18f)
                knob(8f, 6f)
                knob(16f, 12f)
                knob(10f, 18f)
            }
            GlyphType.Close -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            GlyphType.Check -> {
                line(5f, 12f, 10f, 17f)
                line(10f, 17f, 19f, 7f)
            }
            GlyphType.Image -> {
                // A framed picture: a hill and a sun.
                line(4f, 5f, 20f, 5f)
                line(20f, 5f, 20f, 19f)
                line(20f, 19f, 4f, 19f)
                line(4f, 19f, 4f, 5f)
                line(4f, 17f, 10f, 11f)
                line(10f, 11f, 16f, 17f)
                knob(15f, 9.5f)
            }
            GlyphType.Share -> {
                // An arrow leaving an open tray.
                line(12f, 4f, 12f, 15f)
                line(7f, 9f, 12f, 4f)
                line(12f, 4f, 17f, 9f)
                line(4f, 13f, 4f, 20f)
                line(4f, 20f, 20f, 20f)
                line(20f, 20f, 20f, 13f)
            }
        }
    }
}

/** A square, bordered 44dp hit target holding one [Glyph]. */
@Composable
fun GlyphButton(
    type: GlyphType,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    val haptics = rememberEssageHaptics()
    Box(
        modifier = modifier
            .size(44.dp)
            .background(if (accent) colors.accent else Color.Transparent)
            .border(EssageTheme.stroke.regular, colors.line)
            .clickable(role = Role.Button) {
                haptics.press()
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(type = type, color = if (accent) colors.onAccent else colors.content)
    }
}
