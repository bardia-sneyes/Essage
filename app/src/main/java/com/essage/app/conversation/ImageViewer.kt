package com.essage.app.conversation

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Size
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.telephony.Attachment
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * Full-screen picture on a dark stage: pinch to zoom, drag to pan, double-tap to spring in or
 * out. The bar floats on frosted glass over the picture.
 */
@Composable
internal fun ImageViewer(
    attachment: Attachment,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val spacing = EssageTheme.spacing
        val reduced = EssageTheme.reducedMotion
        val scope = rememberCoroutineScope()
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        var bounds by remember { mutableStateOf(IntSize.Zero) }
        val appear = rememberEntrance("viewer", 0, play = true)

        // Never pan the picture further than its zoomed edges.
        fun clamp(value: Offset, zoom: Float): Offset {
            val maxX = bounds.width * (zoom - 1f) / 2f
            val maxY = bounds.height * (zoom - 1f) / 2f
            return Offset(value.x.coerceIn(-maxX, maxX), value.y.coerceIn(-maxY, maxY))
        }

        // The stage is dark in both themes: a photo reads best on black.
        EssageTheme(darkTheme = true) {
            val colors = EssageTheme.colors
            Box(
                Modifier
                    .fillMaxSize()
                    .background(colors.background),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .onSizeChanged { bounds = it }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = {
                                    val from = scale
                                    val fromOffset = offset
                                    val to = if (scale > 1f) 1f else DOUBLE_TAP_ZOOM
                                    scope.launch {
                                        animate(0f, 1f, animationSpec = EssageMotion.standard<Float>().orSnap(reduced)) { t, _ ->
                                            scale = from + (to - from) * t
                                            offset = if (to == 1f) fromOffset * (1f - t) else clamp(fromOffset, scale)
                                        }
                                    }
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val next = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                                scale = next
                                offset = if (next == 1f) Offset.Zero else clamp(offset + pan, next)
                            }
                        },
                ) {
                    // The one place a picture is decoded at its own size, under a key of its own.
                    val context = LocalPlatformContext.current
                    val request = remember(context, attachment.uri) {
                        ImageRequest.Builder(context)
                            .data(attachment.uri)
                            .size(Size.ORIGINAL)
                            .memoryCacheKey(attachment.uri + "#full")
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = attachment.name ?: stringResource(R.string.conv_picture),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .entrance({ appear.value }, distance = 0.dp, scaleFrom = 0.92f)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = spacing.gutter, vertical = spacing.s),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s),
                ) {
                    GlyphButton(type = GlyphType.Close, label = stringResource(R.string.conv_close), onClick = onDismiss)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        GlassSurface(shape = EssageTheme.shapes.pill) {
                            Text(
                                text = attachment.name ?: stringResource(R.string.conv_picture),
                                style = EssageTheme.typography.label.copy(
                                    fontFamily = EssageTheme.typography.fonts.medium,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = spacing.l, vertical = spacing.s + spacing.xxs),
                            )
                        }
                    }
                    GlyphButton(type = GlyphType.Share, label = stringResource(R.string.conv_share), onClick = onShare)
                }
            }
        }
    }
}
