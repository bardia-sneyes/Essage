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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/** The handful of icons Essage needs, drawn as hard strokes on a 24-unit grid. */
enum class GlyphType {
    Plus, Back, Send, Settings, Close, Check, Image, Share,
    Search, Trash, Read, Unread, Copy, Undo, Pin, Archive,
    More, Clock, Mute, Block,
}

@Composable
fun Glyph(
    type: GlyphType,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
) {
    // Arrows point along the reading direction, so they flip in right-to-left layouts.
    val mirrored = (type == GlyphType.Back || type == GlyphType.Send) &&
        LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size).then(if (mirrored) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier)) {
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
            GlyphType.Search -> {
                // A square lens: hard edges even here.
                line(4f, 4f, 15f, 4f)
                line(15f, 4f, 15f, 15f)
                line(15f, 15f, 4f, 15f)
                line(4f, 15f, 4f, 4f)
                line(15f, 15f, 20f, 20f)
            }
            GlyphType.Trash -> {
                line(4f, 6f, 20f, 6f)
                line(9f, 3f, 15f, 3f)
                line(6f, 6f, 7f, 21f)
                line(7f, 21f, 17f, 21f)
                line(17f, 21f, 18f, 6f)
                line(10f, 10f, 10f, 17f)
                line(14f, 10f, 14f, 17f)
            }
            GlyphType.Read -> {
                // An envelope with its flap folded open.
                line(4f, 10f, 12f, 4f)
                line(12f, 4f, 20f, 10f)
                line(4f, 10f, 4f, 20f)
                line(4f, 20f, 20f, 20f)
                line(20f, 20f, 20f, 10f)
                line(4f, 10f, 12f, 15f)
                line(12f, 15f, 20f, 10f)
            }
            GlyphType.Unread -> {
                // A closed envelope with a square dot: something waits.
                line(3f, 7f, 17f, 7f)
                line(3f, 7f, 3f, 19f)
                line(3f, 19f, 21f, 19f)
                line(21f, 19f, 21f, 12f)
                line(3f, 7f, 12f, 13f)
                line(12f, 13f, 16f, 10.5f)
                knob(20f, 6f)
            }
            GlyphType.Copy -> {
                line(9f, 9f, 20f, 9f)
                line(20f, 9f, 20f, 20f)
                line(20f, 20f, 9f, 20f)
                line(9f, 20f, 9f, 9f)
                line(4f, 15f, 4f, 4f)
                line(4f, 4f, 15f, 4f)
            }
            GlyphType.Undo -> {
                line(5f, 9f, 16f, 9f)
                line(16f, 9f, 19f, 12f)
                line(19f, 12f, 19f, 16f)
                line(19f, 16f, 16f, 19f)
                line(16f, 19f, 9f, 19f)
                line(9f, 4f, 4f, 9f)
                line(4f, 9f, 9f, 14f)
            }
            GlyphType.Pin -> {
                line(8f, 4f, 16f, 4f)
                line(9f, 4f, 9f, 11f)
                line(15f, 4f, 15f, 11f)
                line(5f, 14f, 19f, 14f)
                line(9f, 11f, 5f, 14f)
                line(15f, 11f, 19f, 14f)
                line(12f, 14f, 12f, 21f)
            }
            GlyphType.Archive -> {
                line(3f, 4f, 21f, 4f)
                line(21f, 4f, 21f, 9f)
                line(21f, 9f, 3f, 9f)
                line(3f, 9f, 3f, 4f)
                line(5f, 9f, 5f, 20f)
                line(5f, 20f, 19f, 20f)
                line(19f, 20f, 19f, 9f)
                line(10f, 13f, 14f, 13f)
            }
            GlyphType.More -> {
                knob(5f, 12f)
                knob(12f, 12f)
                knob(19f, 12f)
            }
            GlyphType.Clock -> {
                // A square face: the hands are the only thing that says "time".
                line(4f, 4f, 20f, 4f)
                line(20f, 4f, 20f, 20f)
                line(20f, 20f, 4f, 20f)
                line(4f, 20f, 4f, 4f)
                line(12f, 12f, 12f, 7f)
                line(12f, 12f, 16f, 12f)
            }
            GlyphType.Mute -> {
                // A speaker with a hard X beside it.
                line(3f, 9f, 7f, 9f)
                line(7f, 9f, 12f, 5f)
                line(12f, 5f, 12f, 19f)
                line(12f, 19f, 7f, 15f)
                line(7f, 15f, 3f, 15f)
                line(3f, 15f, 3f, 9f)
                line(15f, 9f, 21f, 15f)
                line(21f, 9f, 15f, 15f)
            }
            GlyphType.Block -> {
                line(4f, 4f, 20f, 4f)
                line(20f, 4f, 20f, 20f)
                line(20f, 20f, 4f, 20f)
                line(4f, 20f, 4f, 4f)
                line(6f, 18f, 18f, 6f)
            }
        }
    }
}

/**
 * A square 44dp hit target holding one [Glyph]: the icon button of the system.
 * [bordered] false drops the frame, for glyphs sitting inside another bordered element.
 */
@Composable
fun GlyphButton(
    type: GlyphType,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    bordered: Boolean = true,
    enabled: Boolean = true,
) {
    val colors = EssageTheme.colors
    val haptics = rememberEssageHaptics()
    val frame = if (bordered) Modifier.border(EssageTheme.stroke.regular, colors.line) else Modifier
    Box(
        modifier = modifier
            .size(44.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .background(if (accent) colors.accent else Color.Transparent)
            .then(frame)
            .clickable(role = Role.Button, enabled = enabled) {
                haptics.press()
                onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(type = type, color = if (accent) colors.onAccent else colors.content)
    }
}
