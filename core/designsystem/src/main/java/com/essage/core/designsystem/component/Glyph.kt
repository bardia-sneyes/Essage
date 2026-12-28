package com.essage.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/** The icons Essage needs, drawn as soft rounded strokes on a 24-unit grid. */
enum class GlyphType {
    Plus, Back, Send, Settings, Close, Check, Image, Share,
    Search, Trash, Read, Unread, Copy, Undo, Pin, Archive,
    More, Clock, Mute, Block, Compose, Sparkle, ChevronDown,
    Unmute, Unpin, Unarchive, Select, SelectAll, Checklist, Flag, Percent, Wallet,
}

@Composable
fun Glyph(
    type: GlyphType,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
) {
    // The back arrow points against the reading direction, so it flips in right-to-left layouts.
    val mirrored = type == GlyphType.Back && LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier.size(size).then(if (mirrored) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier)) {
        drawGlyph(type, color)
    }
}

private fun DrawScope.drawGlyph(type: GlyphType, color: Color) {
    val u = size.minDimension / 24f
    val stroke = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun path(block: Path.() -> Unit) = drawPath(Path().apply(block), color, style = stroke)
    fun Path.m(x: Float, y: Float) = moveTo(x * u, y * u)
    fun Path.l(x: Float, y: Float) = lineTo(x * u, y * u)
    fun Path.q(cx: Float, cy: Float, x: Float, y: Float) = quadraticTo(cx * u, cy * u, x * u, y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = stroke.width, cap = StrokeCap.Round)
    fun ring(cx: Float, cy: Float, r: Float) = drawCircle(color, r * u, Offset(cx * u, cy * u), style = stroke)
    fun dot(cx: Float, cy: Float, r: Float = 1.6f) = drawCircle(color, r * u, Offset(cx * u, cy * u))
    fun box(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(
        color,
        topLeft = Offset(x * u, y * u),
        size = Size(w * u, h * u),
        cornerRadius = CornerRadius(r * u),
        style = stroke,
    )
    when (type) {
        GlyphType.Plus -> {
            line(12f, 5f, 12f, 19f)
            line(5f, 12f, 19f, 12f)
        }
        GlyphType.Back -> path {
            m(15f, 5f); l(8f, 12f); l(15f, 19f)
        }
        GlyphType.Send -> {
            // An arrow rising out of the composer.
            line(12f, 19f, 12f, 5.5f)
            path { m(6.5f, 11f); l(12f, 5.5f); l(17.5f, 11f) }
        }
        GlyphType.Settings -> {
            line(4f, 8f, 20f, 8f)
            line(4f, 16f, 20f, 16f)
            drawCircle(color, 2.6f * u, Offset(9f * u, 8f * u))
            drawCircle(color, 2.6f * u, Offset(15f * u, 16f * u))
        }
        GlyphType.Close -> {
            line(6.5f, 6.5f, 17.5f, 17.5f)
            line(17.5f, 6.5f, 6.5f, 17.5f)
        }
        GlyphType.Check -> path {
            m(5f, 12.5f); l(10f, 17.5f); l(19f, 7f)
        }
        GlyphType.Image -> {
            box(3.5f, 4.5f, 17f, 15f, 4f)
            path { m(4f, 17f); l(9f, 12f); l(13f, 15.5f); l(15.5f, 13f); l(20f, 17f) }
            dot(15f, 9f, 1.5f)
        }
        GlyphType.Share -> {
            line(12f, 3.5f, 12f, 14.5f)
            path { m(8f, 7.5f); l(12f, 3.5f); l(16f, 7.5f) }
            path { m(7f, 11f); l(6f, 11f); q(4.5f, 11f, 4.5f, 12.5f); l(4.5f, 19f); q(4.5f, 20.5f, 6f, 20.5f); l(18f, 20.5f); q(19.5f, 20.5f, 19.5f, 19f); l(19.5f, 12.5f); q(19.5f, 11f, 18f, 11f); l(17f, 11f) }
        }
        GlyphType.Search -> {
            ring(10.5f, 10.5f, 6.5f)
            line(15.5f, 15.5f, 20f, 20f)
        }
        GlyphType.Trash -> {
            line(4f, 6.5f, 20f, 6.5f)
            path { m(9f, 6.5f); l(9.5f, 4f); l(14.5f, 4f); l(15f, 6.5f) }
            path { m(6f, 6.5f); l(7f, 19f); q(7.2f, 20.5f, 8.7f, 20.5f); l(15.3f, 20.5f); q(16.8f, 20.5f, 17f, 19f); l(18f, 6.5f) }
            line(10f, 10.5f, 10f, 16.5f)
            line(14f, 10.5f, 14f, 16.5f)
        }
        GlyphType.Read -> {
            path { m(3.5f, 10f); l(12f, 4f); l(20.5f, 10f); l(20.5f, 18f); q(20.5f, 20f, 18.5f, 20f); l(5.5f, 20f); q(3.5f, 20f, 3.5f, 18f); close() }
            path { m(4f, 10.5f); l(12f, 15f); l(20f, 10.5f) }
        }
        GlyphType.Unread -> {
            box(3f, 6f, 18f, 13f, 3f)
            path { m(3.5f, 7.5f); l(12f, 13f); l(16f, 10.5f) }
            drawCircle(color, 3f * u, Offset(19.5f * u, 6f * u))
        }
        GlyphType.Copy -> {
            box(8.5f, 8.5f, 12f, 12f, 3f)
            path { m(15.5f, 5.5f); q(15.5f, 3.5f, 13.5f, 3.5f); l(6f, 3.5f); q(3.5f, 3.5f, 3.5f, 6f); l(3.5f, 13.5f); q(3.5f, 15.5f, 5.5f, 15.5f) }
        }
        GlyphType.Undo -> {
            path { m(8.5f, 4.5f); l(4f, 9f); l(8.5f, 13.5f) }
            path { m(4.5f, 9f); l(14f, 9f); q(20f, 9f, 20f, 14f); q(20f, 19.5f, 14f, 19.5f); l(9f, 19.5f) }
        }
        GlyphType.Pin -> {
            path { m(9f, 3.5f); l(15f, 3.5f); l(14.5f, 10f); l(18f, 14f); l(6f, 14f); l(9.5f, 10f); close() }
            line(12f, 14f, 12f, 20.5f)
        }
        GlyphType.Archive -> {
            box(3f, 4f, 18f, 5f, 1.8f)
            path { m(5f, 9f); l(5f, 18f); q(5f, 20f, 7f, 20f); l(17f, 20f); q(19f, 20f, 19f, 18f); l(19f, 9f) }
            line(10f, 13f, 14f, 13f)
        }
        GlyphType.More -> {
            dot(5.5f, 12f)
            dot(12f, 12f)
            dot(18.5f, 12f)
        }
        GlyphType.Clock -> {
            ring(12f, 12f, 8.5f)
            path { m(12f, 7.5f); l(12f, 12f); l(15f, 14f) }
        }
        GlyphType.Mute -> {
            path { m(4f, 9.5f); l(7f, 9.5f); l(11.5f, 5.5f); l(11.5f, 18.5f); l(7f, 14.5f); l(4f, 14.5f); close() }
            line(15.5f, 9.5f, 20.5f, 14.5f)
            line(20.5f, 9.5f, 15.5f, 14.5f)
        }
        GlyphType.Block -> {
            ring(12f, 12f, 8.5f)
            line(6f, 18f, 18f, 6f)
        }
        GlyphType.Compose -> {
            path { m(12f, 4f); l(6.5f, 4f); q(4f, 4f, 4f, 6.5f); l(4f, 17.5f); q(4f, 20f, 6.5f, 20f); l(17.5f, 20f); q(20f, 20f, 20f, 17.5f); l(20f, 12f) }
            path { m(17.5f, 3.5f); l(20.5f, 6.5f); l(12.5f, 14.5f); l(9f, 15f); l(9.5f, 11.5f); close() }
        }
        GlyphType.Sparkle -> {
            path { m(12f, 3f); q(12.8f, 10.2f, 21f, 12f); q(12.8f, 13.8f, 12f, 21f); q(11.2f, 13.8f, 3f, 12f); q(11.2f, 10.2f, 12f, 3f); close() }
        }
        GlyphType.ChevronDown -> path {
            m(6f, 9.5f); l(12f, 15.5f); l(18f, 9.5f)
        }
        GlyphType.Unmute -> {
            path { m(4f, 9.5f); l(7f, 9.5f); l(11.5f, 5.5f); l(11.5f, 18.5f); l(7f, 14.5f); l(4f, 14.5f); close() }
            path { m(15f, 9f); q(17f, 12f, 15f, 15f) }
            path { m(18f, 6.5f); q(22f, 12f, 18f, 17.5f) }
        }
        GlyphType.Unpin -> {
            // The pin, open where the slash crosses it.
            path { m(10f, 3.5f); l(15f, 3.5f); l(14.5f, 9.5f) }
            path { m(9.3f, 10.2f); l(6f, 14f); l(13f, 14f) }
            line(12f, 14f, 12f, 20.5f)
            line(4.5f, 4.5f, 19.5f, 19.5f)
        }
        GlyphType.Unarchive -> {
            box(3f, 4f, 18f, 5f, 1.8f)
            path { m(5f, 9f); l(5f, 18f); q(5f, 20f, 7f, 20f); l(17f, 20f); q(19f, 20f, 19f, 18f); l(19f, 9f) }
            line(12f, 17f, 12f, 12.2f)
            path { m(9.6f, 14.4f); l(12f, 12f); l(14.4f, 14.4f) }
        }
        GlyphType.Select -> {
            ring(12f, 12f, 8.5f)
            path { m(8.2f, 12.3f); l(11f, 15f); l(16f, 9.5f) }
        }
        GlyphType.SelectAll -> {
            // A checked card with another behind it.
            box(3.5f, 7.5f, 13f, 13f, 3.5f)
            path { m(7f, 14.2f); l(9.3f, 16.4f); l(13.2f, 12f) }
            path { m(8f, 3.5f); l(17f, 3.5f); q(20.5f, 3.5f, 20.5f, 7f); l(20.5f, 16f) }
        }
        GlyphType.Flag -> {
            line(5.5f, 4f, 5.5f, 20.5f)
            path { m(5.5f, 5f); q(9f, 3f, 12f, 5f); q(15f, 7f, 18.5f, 5f); l(18.5f, 13f); q(15f, 15f, 12f, 13f); q(9f, 11f, 5.5f, 13f) }
        }
        GlyphType.Percent -> {
            line(17.5f, 6.5f, 6.5f, 17.5f)
            ring(7.6f, 7.6f, 2.5f)
            ring(16.4f, 16.4f, 2.5f)
        }
        GlyphType.Wallet -> {
            path { m(17f, 7.5f); l(17f, 6f); q(17f, 4f, 15f, 4f); l(6f, 4f); q(3.5f, 4f, 3.5f, 6f) }
            path { m(3.5f, 6f); q(3.5f, 7.5f, 5.5f, 7.5f); l(18f, 7.5f); q(20.5f, 7.5f, 20.5f, 10f); l(20.5f, 17.5f); q(20.5f, 20f, 18f, 20f); l(6f, 20f); q(3.5f, 20f, 3.5f, 17.5f); close() }
            dot(16.2f, 13.75f, 1.5f)
        }
        GlyphType.Checklist -> {
            path { m(3.5f, 7f); l(5.3f, 8.8f); l(8.7f, 5f) }
            path { m(3.5f, 16.5f); l(5.3f, 18.3f); l(8.7f, 14.5f) }
            line(12.5f, 7f, 20.5f, 7f)
            line(12.5f, 16.5f, 20.5f, 16.5f)
        }
    }
}

/**
 * A round 44dp button holding one [Glyph]: the icon button of the system. Its hit target is at
 * least 48dp, whatever [size]. Sits on a glass disc; [accent] fills it with the brand gradient and
 * a glow; [bordered] false leaves it bare, for glyphs inside another surface. Above zero, [badge] is
 * a count on its shoulder; say it in [label] too. Pressing sinks it on a spring.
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
    size: Dp = 44.dp,
    badge: Int = 0,
) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "glyphPress",
    )
    val face = when {
        accent -> Modifier
            .glow(CircleShape, 14.dp, brush = colors.brand, offsetY = 4.dp, alpha = 0.3f)
            .background(colors.brand, CircleShape)
            .gradientBorder(1.dp, TopSheen, CircleShape)
        bordered -> Modifier.glass(CircleShape, colors)
        else -> Modifier
    }
    // The click area is outermost and at least the 48dp touch minimum; the visible disc stays [size].
    Box(
        modifier = modifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                enabled = enabled,
            ) {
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
                alpha = if (enabled) 1f else 0.4f
            },
    ) {
        Box(Modifier.matchParentSize().then(face), contentAlignment = Alignment.Center) {
            Glyph(type = type, color = if (accent) colors.onAccent else colors.content, size = 22.dp)
        }
        // Over the disc's rim, and within the touch target, so nothing cuts it when the button fades.
        if (badge > 0) CountBadge(badge, Modifier.align(Alignment.TopEnd).offset(x = 2.dp, y = (-2).dp))
    }
}
