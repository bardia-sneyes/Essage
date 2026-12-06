package com.essage.core.designsystem.component

import android.graphics.BlurMaskFilter
import android.graphics.Matrix
import android.graphics.SweepGradient
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageColors
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ShadowSpec
import kotlinx.coroutines.delay

/*
 * Light, depth and motion primitives the components are built from: soft glows instead of hard
 * shadows, gradient hairlines, an aurora behind hero screens, shimmer and staggered entrances.
 * Each is a single draw-phase modifier, so animating it never recomposes anything.
 */

/**
 * A soft blurred light behind the element, in [shape], [offsetY] below it. With a [brush] the
 * light takes its colors (a brand glow); otherwise [color]. Drawn with a blur mask filter, which
 * every supported Android version renders on the GPU.
 */
fun Modifier.glow(
    shape: Shape,
    radius: Dp,
    color: Color = Color.Black,
    brush: Brush? = null,
    offsetY: Dp = 0.dp,
    alpha: Float = 1f,
    spread: Dp = 0.dp,
): Modifier = this then GlowElement(shape, radius, color, brush, offsetY, spread, alpha, null)

/**
 * [glow] whose [alpha] is read in the draw phase: pass a lambda that reads animated state (a
 * press, a fade) and the animation redraws the glow without recomposing, or rebuilding its blur.
 */
fun Modifier.glow(
    shape: Shape,
    radius: Dp,
    color: Color = Color.Black,
    brush: Brush? = null,
    offsetY: Dp = 0.dp,
    spread: Dp = 0.dp,
    alpha: () -> Float,
): Modifier = this then GlowElement(shape, radius, color, brush, offsetY, spread, 1f, alpha)

/**
 * The node behind [glow]. A node element compares by its parameters, so recomposing with equal
 * ones (the brand brush is rebuilt on every access, but equal by value) keeps the paint, blur
 * and outline instead of building them again; only a changed size, density or parameter does.
 */
private data class GlowElement(
    val shape: Shape,
    val radius: Dp,
    val color: Color,
    val brush: Brush?,
    val offsetY: Dp,
    val spread: Dp,
    val alpha: Float,
    val alphaProvider: (() -> Float)?,
) : ModifierNodeElement<GlowNode>() {
    override fun create() = GlowNode(this)

    override fun update(node: GlowNode) = node.update(this)
}

private class GlowNode(private var spec: GlowElement) : Modifier.Node(), DrawModifierNode {
    private var paint: Paint? = null
    private var baseAlpha = 1f
    private var outline: Outline? = null
    private var builtSize = Size.Unspecified
    private var builtDirection: LayoutDirection? = null
    private var builtDensity = 0f
    private var grow = 0f
    private var dy = 0f

    fun update(next: GlowElement) {
        if (next == spec) return
        // A new alpha alone (a fading glow) redraws; only a different look rebuilds the paint.
        if (next.copy(alpha = spec.alpha, alphaProvider = spec.alphaProvider) != spec) paint = null
        spec = next
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val a = (spec.alphaProvider?.invoke() ?: spec.alpha).coerceIn(0f, 1f)
        if (a > 0f) {
            if (paint == null || size != builtSize || layoutDirection != builtDirection || density != builtDensity) {
                build()
            }
            val p = paint ?: return
            p.alpha = baseAlpha * a
            translate(-grow, dy - grow) {
                drawIntoCanvas { it.drawOutline(outline ?: return@drawIntoCanvas, p) }
            }
        }
        drawContent()
    }

    private fun ContentDrawScope.build() {
        val blur = spec.radius.toPx()
        grow = spec.spread.toPx()
        dy = spec.offsetY.toPx()
        val grownSize = Size(size.width + grow * 2, size.height + grow * 2)
        outline = spec.shape.createOutline(grownSize, layoutDirection, this)
        val built = Paint().apply {
            val brush = spec.brush
            if (brush != null) brush.applyTo(grownSize, this, 1f) else color = spec.color
            asFrameworkPaint().apply {
                isAntiAlias = true
                if (blur > 0f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
            }
        }
        // The colors' own alpha stays; the glow's alpha scales it at draw time.
        baseAlpha = built.alpha
        paint = built
        builtSize = size
        builtDirection = layoutDirection
        builtDensity = density
    }
}

/** A layered drop shadow from an elevation level ([EssageTheme.elevation]). */
fun Modifier.softShadow(shape: Shape, spec: ShadowSpec, color: Color, enabled: Boolean = true): Modifier =
    if (!enabled) this else glow(shape, spec.radius, color, offsetY = spec.offsetY, alpha = spec.alpha)

/** A hairline in [brush] around [shape], drawn over the content's background. */
fun Modifier.gradientBorder(width: Dp, brush: Brush, shape: Shape, alpha: Float = 1f): Modifier = drawWithCache {
    val stroke = width.toPx()
    val inset = stroke / 2
    val outline = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
    onDrawWithContent {
        drawContent()
        if (alpha > 0f) {
            translate(inset, inset) { drawOutline(outline, brush, alpha = alpha, style = Stroke(stroke)) }
        }
    }
}

/**
 * Frosted glass without a backdrop: a translucent fill, a hairline border and a highlight
 * catching the top edge. [solid] is for glass over busy content that can't be blurred: the fill
 * becomes nearly opaque so text behind it never fights the text on it.
 */
fun Modifier.glass(shape: Shape, colors: EssageColors, solid: Boolean = false, border: Boolean = true): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val stroke = 1.dp.toPx()
        val inset = stroke / 2
        val borderOutline = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
        val edge = Brush.verticalGradient(
            0f to colors.glassHighlight,
            0.45f to colors.glassBorder,
            1f to colors.glassBorder,
        )
        val fill = if (solid) colors.glassSolid else colors.glass
        onDrawWithContent {
            drawOutline(outline, fill)
            drawContent()
            if (border) translate(inset, inset) { drawOutline(borderOutline, edge, style = Stroke(stroke)) }
        }
    }

/**
 * An animated border: the brand gradient sweeping around [shape] once every [periodMillis].
 * [angle] is read in the draw phase only. Static (pointing up-left) with animations removed.
 */
fun Modifier.sweepBorder(
    width: Dp,
    shape: Shape,
    colors: List<Color>,
    angle: () -> Float,
    alpha: () -> Float = { 1f },
): Modifier = drawWithCache {
    val stroke = width.toPx()
    val inset = stroke / 2
    val outline = shape.createOutline(Size(size.width - stroke, size.height - stroke), layoutDirection, this)
    val cx = size.width / 2
    val cy = size.height / 2
    // Close the loop so the sweep has no seam.
    val loop = (colors + colors.first()).map { it.toArgb() }.toIntArray()
    val shader = SweepGradient(cx, cy, loop, null)
    val matrix = Matrix()
    onDrawWithContent {
        drawContent()
        val a = alpha()
        if (a > 0f) {
            matrix.setRotate(angle(), cx, cy)
            shader.setLocalMatrix(matrix)
            translate(inset, inset) {
                drawOutline(outline, ShaderBrush(shader), alpha = a, style = Stroke(stroke))
            }
        }
    }
}

/**
 * A slowly turning angle in degrees for [sweepBorder]. Frozen at 225 while not [active] (so an
 * idle field costs no frames) and with reduced motion.
 */
@Composable
fun rememberSweepAngle(active: Boolean = true, periodMillis: Int = 4_000): State<Float> {
    if (!active || EssageTheme.reducedMotion) return remember { mutableFloatStateOf(225f) }
    val transition = rememberInfiniteTransition(label = "sweep")
    return transition.animateFloat(
        initialValue = 225f,
        targetValue = 225f + 360f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing)),
        label = "sweepAngle",
    )
}

/**
 * The backdrop of hero screens: three large, soft brand-colored lights. With [drift] they move
 * slowly on a long loop (the welcome screen); otherwise they hold still, which is what a screen
 * with glass over a list wants: a moving backdrop redraws, and re-blurs, every frame even when
 * nothing else changes. With animations removed (or in tests) the lights hold still too.
 * [intensity] scales them; [anchorTop] keeps them in the upper part of the screen.
 */
@Composable
fun AuroraBackground(
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
    anchorTop: Boolean = true,
    drift: Boolean = false,
) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val phase = if (reduced || !drift) {
        remember { mutableFloatStateOf(0f) }
    } else {
        rememberInfiniteTransition(label = "aurora").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(EssageMotion.AURORA_MILLIS, easing = LinearEasing),
                RepeatMode.Reverse,
            ),
            label = "auroraPhase",
        )
    }
    val strength = (if (colors.isDark) 0.34f else 0.20f) * intensity
    Box(
        modifier.drawBehind {
            val t = phase.value
            val w = size.width
            val h = if (anchorTop) minOf(size.height, w * 1.6f) else size.height
            fun blob(color: Color, cx: Float, cy: Float, r: Float, a: Float) {
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to color.copy(alpha = a),
                        0.55f to color.copy(alpha = a * 0.35f),
                        1f to Color.Transparent,
                        center = Offset(cx, cy),
                        radius = r,
                    ),
                    radius = r,
                    center = Offset(cx, cy),
                )
            }
            val s = kotlin.math.sin(t * Math.PI * 2).toFloat()
            val c = kotlin.math.cos(t * Math.PI * 2).toFloat()
            blob(colors.glowStart, w * (0.12f + 0.10f * s), h * (0.06f + 0.05f * c), w * 0.85f, strength)
            blob(colors.glowMid, w * (0.80f - 0.12f * c), h * (0.02f + 0.06f * s), w * 0.75f, strength * 0.9f)
            blob(colors.glowEnd, w * (0.55f + 0.18f * s), h * (0.30f - 0.06f * c), w * 0.70f, strength * 0.55f)
        },
    )
}

/**
 * The 0..1 position of a shimmer highlight sweeping across skeletons, looping. Held at 0.5 when
 * animations are removed.
 */
@Composable
fun rememberShimmer(): State<Float> {
    if (EssageTheme.reducedMotion) return remember { mutableFloatStateOf(0.5f) }
    return rememberInfiniteTransition(label = "shimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_400, easing = LinearEasing)),
        label = "shimmerPosition",
    )
}

/** Fills [shape] with [base] and a soft highlight band at [position] (see [rememberShimmer]). */
fun Modifier.shimmer(shape: Shape, base: Color, highlight: Color, position: () -> Float): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind {
        drawOutline(outline, base)
        val band = size.width * 0.6f
        val x = -band + (size.width + band * 2) * position()
        drawOutline(
            outline,
            Brush.horizontalGradient(
                0f to Color.Transparent,
                0.5f to highlight,
                1f to Color.Transparent,
                startX = x - band,
                endX = x + band,
            ),
        )
    }
}

/**
 * A staggered first-appearance: 0 -> 1 on an entrance spring, [index] steps after the first.
 * Only the first [EssageMotion.STAGGER_LIMIT] items wait their turn; later ones (scrolled to)
 * come in at once. [play] false (or reduced motion) starts it finished.
 */
@Composable
fun rememberEntrance(key: Any, index: Int, play: Boolean): Animatable<Float, *> {
    val reduced = EssageTheme.reducedMotion
    val progress = remember(key) { Animatable(if (play && !reduced) 0f else 1f) }
    LaunchedEffect(progress) {
        if (progress.value < 1f) {
            delay(EssageMotion.STAGGER_MILLIS * index.coerceIn(0, EssageMotion.STAGGER_LIMIT))
            progress.animateTo(1f, EssageMotion.entrance())
        }
    }
    return progress
}

/** Fades and lifts the element into place as [progress] goes 0 -> 1; read in the draw phase. */
fun Modifier.entrance(progress: () -> Float, distance: Dp = 18.dp, scaleFrom: Float = 0.98f): Modifier =
    graphicsLayer {
        val p = progress()
        if (p < 1f) {
            alpha = p.coerceIn(0f, 1f)
            // No offscreen buffer: it would clip glows to the element's bounds while fading.
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            translationY = (1f - p) * distance.toPx()
            val s = scaleFrom + (1f - scaleFrom) * p
            scaleX = s
            scaleY = s
        }
    }

/** Fades a content edge into transparency so scrolling content dissolves under glass. */
fun Modifier.fadingEdge(top: Dp = 0.dp, bottom: Dp = 0.dp): Modifier = graphicsLayer {
    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    val t = top.toPx()
    val b = bottom.toPx()
    if (t > 0f) {
        drawRect(
            Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = t),
            size = Size(size.width, t),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }
    if (b > 0f) {
        drawRect(
            Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - b, endY = size.height),
            topLeft = Offset(0f, size.height - b),
            size = Size(size.width, b),
            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }
}
