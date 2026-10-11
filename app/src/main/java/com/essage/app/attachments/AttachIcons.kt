package com.essage.app.attachments

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Icons for the attachment sheet and media bubbles, drawn like the design system's glyphs. */
enum class AttachIcon { Gallery, Camera, Video, File, Contact, Mic, Location, Play, Pause, Stop, Pin }

/** Soft rounded strokes on a 24-unit grid, matching core/designsystem Glyph. */
@Composable
fun AttachGlyph(
    icon: AttachIcon,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    color: Color = LocalContentColor.current,
) {
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun path(fill: Boolean = false, block: Path.() -> Unit) {
            val p = Path().apply(block)
            if (fill) drawPath(p, color) else drawPath(p, color, style = stroke)
        }
        fun Path.m(x: Float, y: Float) = moveTo(x * u, y * u)
        fun Path.l(x: Float, y: Float) = lineTo(x * u, y * u)
        fun Path.q(cx: Float, cy: Float, x: Float, y: Float) = quadraticTo(cx * u, cy * u, x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = stroke.width, cap = StrokeCap.Round)
        fun ring(cx: Float, cy: Float, r: Float) = drawCircle(color, r * u, Offset(cx * u, cy * u), style = stroke)
        fun dot(cx: Float, cy: Float, r: Float) = drawCircle(color, r * u, Offset(cx * u, cy * u))
        fun box(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Boolean = false) = drawRoundRect(
            color,
            topLeft = Offset(x * u, y * u),
            size = Size(w * u, h * u),
            cornerRadius = CornerRadius(r * u),
            style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else stroke,
        )
        when (icon) {
            AttachIcon.Gallery -> {
                box(3.5f, 4.5f, 17f, 15f, 4f)
                path { m(4f, 17f); l(9f, 12f); l(13f, 15.5f); l(15.5f, 13f); l(20f, 17f) }
                dot(15f, 9f, 1.5f)
            }
            AttachIcon.Camera -> {
                path {
                    m(4f, 9f); q(4f, 7f, 6f, 7f); l(8f, 7f); l(9.5f, 5f); l(14.5f, 5f); l(16f, 7f); l(18f, 7f)
                    q(20f, 7f, 20f, 9f); l(20f, 17f); q(20f, 19f, 18f, 19f); l(6f, 19f); q(4f, 19f, 4f, 17f); close()
                }
                ring(12f, 13f, 3.3f)
            }
            AttachIcon.Video -> {
                box(3f, 6.5f, 12.5f, 11f, 3f)
                path { m(15.5f, 10.5f); l(20.5f, 7.5f); l(20.5f, 16.5f); l(15.5f, 13.5f) }
            }
            AttachIcon.File -> {
                path { m(13.5f, 3.5f); l(7f, 3.5f); q(5f, 3.5f, 5f, 5.5f); l(5f, 18.5f); q(5f, 20.5f, 7f, 20.5f); l(17f, 20.5f); q(19f, 20.5f, 19f, 18.5f); l(19f, 9f); close() }
                path { m(13.5f, 3.5f); l(13.5f, 9f); l(19f, 9f) }
            }
            AttachIcon.Contact -> {
                ring(12f, 9f, 3.5f)
                path { m(5.5f, 19.5f); q(6.5f, 14.5f, 12f, 14.5f); q(17.5f, 14.5f, 18.5f, 19.5f) }
            }
            AttachIcon.Mic -> {
                box(9f, 3.5f, 6f, 11f, 3f)
                path { m(5.5f, 11.5f); q(5.5f, 17.5f, 12f, 17.5f); q(18.5f, 17.5f, 18.5f, 11.5f) }
                line(12f, 17.5f, 12f, 20.5f)
            }
            AttachIcon.Location, AttachIcon.Pin -> {
                path { m(12f, 21f); q(5f, 14.5f, 5f, 10f); q(5f, 3.5f, 12f, 3.5f); q(19f, 3.5f, 19f, 10f); q(19f, 14.5f, 12f, 21f); close() }
                if (icon == AttachIcon.Pin) dot(12f, 10f, 2.6f) else ring(12f, 10f, 2.5f)
            }
            AttachIcon.Play -> path(fill = true) {
                m(8f, 5.5f); l(18.5f, 12f); l(8f, 18.5f); close()
            }
            AttachIcon.Pause -> {
                box(6.5f, 5f, 4f, 14f, 1.4f, fill = true)
                box(13.5f, 5f, 4f, 14f, 1.4f, fill = true)
            }
            AttachIcon.Stop -> box(6.5f, 6.5f, 11f, 11f, 2.5f, fill = true)
        }
    }
}
