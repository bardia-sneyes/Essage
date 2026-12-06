package com.essage.core.designsystem.component

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import com.essage.core.designsystem.theme.EssageTheme

/**
 * What glass surfaces blur: the content drawn by [backdropSource] (a scrolling list, say).
 * Android 12+ with hardware rendering records that content into a layer once per frame and each
 * [GlassSurface] above it draws a blurred, clipped copy of it. Everywhere else (older versions,
 * software rendering in screenshot tests) [layer] is null and the glass falls back to a more
 * opaque tinted fill, as it does on low-RAM devices, where a per-frame blur costs more than it is worth.
 */
@Stable
class Backdrop internal constructor(internal val layer: GraphicsLayer?) {
    /**
     * Where the source sits in the root. State, so the glass draw blocks that read it run again if
     * the source moves (a layout change, a bar sliding in). Only read in the draw phase.
     */
    internal var origin: Offset by mutableStateOf(Offset.Zero)
    val canBlur: Boolean get() = layer != null
}

/**
 * False turns real backdrop blur off, so glass uses its tinted fallback. For renderers that can't
 * blur (JVM screenshot tests draw layers but skip render effects, which would leave sharp content
 * showing through the glass).
 */
val LocalBackdropBlur = staticCompositionLocalOf { true }

@Composable
fun rememberBackdrop(): Backdrop {
    val context = LocalContext.current
    val lowRam = remember(context) { isLowRamDevice(context) }
    val supported = LocalBackdropBlur.current &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !lowRam &&
        LocalView.current.isHardwareAccelerated
    val layer = if (supported) rememberGraphicsLayer() else null
    return remember(layer) { Backdrop(layer) }
}

private fun isLowRamDevice(context: Context): Boolean =
    context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true

/** Records this content as the [backdrop] glass surfaces blur, and draws it as usual. */
fun Modifier.backdropSource(backdrop: Backdrop): Modifier {
    val layer = backdrop.layer ?: return this
    return this
        .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
        .drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
}

/**
 * A frosted surface: content behind it blurred (when a [backdrop] can blur), a translucent tint,
 * a hairline border with a highlight on the top edge. Puts [LocalContentColor] to the theme's
 * content color.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = EssageTheme.shapes.l,
    backdrop: Backdrop? = null,
    blurRadius: Dp = 24.dp,
    border: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = EssageTheme.colors
    val blurring = backdrop?.layer != null
    val blurLayer = if (blurring) rememberGraphicsLayer() else null
    val self = remember { PositionHolder() }
    val blur = if (backdrop != null && blurLayer != null) {
        Modifier
            .onGloballyPositioned { self.value = it.positionInRoot() }
            .drawWithCache {
                val radius = blurRadius.toPx()
                blurLayer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                // Only the strip under this surface (plus what the blur reaches into) is copied and
                // blurred, not the whole screen: the blur's cost follows the surface, every frame.
                val margin = ceil(radius * 2).toInt()
                val area = IntSize(ceil(size.width).toInt() + margin * 2, ceil(size.height).toInt() + margin * 2)
                blurLayer.clip = true
                val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
                onDrawBehind {
                    val source = backdrop.layer ?: return@onDrawBehind
                    val shift = backdrop.origin - self.value
                    blurLayer.record(area) {
                        translate(shift.x + margin, shift.y + margin) { drawLayer(source) }
                    }
                    clipPath(path, ClipOp.Intersect) {
                        translate(-margin.toFloat(), -margin.toFloat()) { drawLayer(blurLayer) }
                    }
                }
            }
    } else {
        Modifier
    }
    Box(
        modifier
            .then(blur)
            .glass(shape, colors, solid = !blurring, border = border),
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.content) {
            content()
        }
    }
}

/** The surface's position in the root, as state: read in the draw block, written after layout. */
private class PositionHolder {
    var value: Offset by mutableStateOf(Offset.Zero)
}
