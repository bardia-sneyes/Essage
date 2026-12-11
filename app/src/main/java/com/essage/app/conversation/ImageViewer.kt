package com.essage.app.conversation

import android.view.WindowManager
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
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
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.telephony.Attachment
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f

/**
 * Full-screen picture on a dark stage: pinch to zoom, drag to pan, double-tap to spring in or
 * out. Pulled down it comes along with the finger while the stage clears, and let go it leaves. The
 * bar floats on frosted glass over the picture.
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
        val pull = remember { PullToClose() }
        val haptics = rememberEssageHaptics()
        val dismiss by rememberUpdatedState(onDismiss)

        // The stage covers everything by itself; as it clears, the screen behind shows undimmed.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }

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
                    .drawBehind { drawRect(colors.background, alpha = 1f - pull.progress(size.height)) },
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
                        }
                        // Innermost, so a pull is taken before the pan above sees it.
                        .pointerInput(Unit) {
                            detectPull(
                                pull = pull,
                                scope = scope,
                                // Zoomed in, a drag pans the picture.
                                enabled = { scale <= 1.01f },
                                reduced = reduced,
                                onReady = haptics::threshold,
                                onClose = { dismiss() },
                            )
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
                                val s = scale * (1f - 0.2f * pull.progress(size.height))
                                scaleX = s
                                scaleY = s
                                translationX = offset.x + pull.offset.x
                                translationY = offset.y + pull.offset.y
                            },
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        // The bar is out of the way well before the picture is.
                        .graphicsLayer { alpha = (1f - 4f * pull.progress(bounds.height.toFloat())).coerceIn(0f, 1f) }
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

/** How far the viewer's picture is pulled from its place, under a finger or on its own way. */
@Stable
private class PullToClose {
    var offset by mutableStateOf(Offset.Zero)

    /** Springing back or leaving. */
    var motion: Job? = null

    /** On its way out: nothing takes hold of it any more. */
    var closing = false

    /** 0 in its place, 1 far enough down a stage of [height] for that to have cleared. */
    fun progress(height: Float): Float = if (height <= 0f) 0f else (offset.y / (height * 0.6f)).coerceIn(0f, 1f)
}

/**
 * A one-finger pull down on [pull]. Past a distance ([onReady]: let go now and it closes), or flicked,
 * it goes on off the screen and then [onClose]; otherwise it springs back. Upward it only gives a little.
 */
private suspend fun PointerInputScope.detectPull(
    pull: PullToClose,
    scope: CoroutineScope,
    enabled: () -> Boolean,
    reduced: Boolean,
    onReady: () -> Unit,
    onClose: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    if (!enabled() || pull.closing) return@awaitEachGesture
    var moved = Offset.Zero
    var taken = false
    var ready = false
    // Where the picture was caught, if it was still springing back.
    var start = Offset.Zero
    val velocity = VelocityTracker()
    velocity.addPosition(down.uptimeMillis, down.position)
    while (true) {
        val event = awaitPointerEvent()
        // A second finger before the pull has begun is a pinch.
        if (!taken && event.changes.size > 1) return@awaitEachGesture
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (change.changedToUpIgnoreConsumed()) break
        moved += change.positionChangeIgnoreConsumed()
        velocity.addPosition(change.uptimeMillis, change.position)
        if (!taken) {
            if (moved.getDistance() < viewConfiguration.touchSlop) continue
            // Sideways there is nothing to pull.
            if (abs(moved.y) < abs(moved.x)) return@awaitEachGesture
            taken = true
            pull.motion?.cancel()
            start = pull.offset
            moved = Offset.Zero
        }
        event.changes.forEach { it.consume() }
        val to = start + moved
        pull.offset = if (to.y >= 0f) to else Offset(to.x * RESIST, to.y * RESIST)
        val far = pull.offset.y > CLOSE_DISTANCE.toPx()
        if (far && !ready) onReady()
        ready = far
    }
    if (!taken) return@awaitEachGesture
    val speed = velocity.calculateVelocity()
    val flick = FLICK_SPEED.toPx()
    // Flung back up it stays, however far down it was.
    val close = pull.offset.y > 0f && speed.y > -flick && (ready || speed.y > flick)
    val from = pull.offset
    if (close) pull.closing = true
    pull.motion = scope.launch {
        when {
            close && reduced -> Unit
            close -> {
                val rest = size.height * 1.1f - from.y
                // At the finger's own pace, within what still reads as one movement.
                val millis = (rest / speed.y.coerceAtLeast(1f) * 1000f).coerceIn(140f, 260f).toInt()
                val drift = speed.x.coerceIn(-flick, flick) * millis / 1000f
                animate(0f, 1f, animationSpec = tween(millis, easing = LinearOutSlowInEasing)) { t, _ ->
                    pull.offset = from + Offset(drift, rest) * t
                }
            }
            else -> animate(0f, 1f, animationSpec = EssageMotion.release<Float>().orSnap(reduced)) { t, _ -> pull.offset = from * (1f - t) }
        }
        if (close) onClose()
    }
}

private const val RESIST = 0.25f
private val CLOSE_DISTANCE = 120.dp
private val FLICK_SPEED = 900.dp
