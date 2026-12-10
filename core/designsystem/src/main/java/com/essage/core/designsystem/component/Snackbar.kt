package com.essage.core.designsystem.component

import androidx.compose.ui.res.stringResource
import com.essage.core.designsystem.R
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import com.essage.core.designsystem.theme.EssagePalette
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

enum class SnackbarTone { Neutral, Danger }

/**
 * A floating dark glass capsule (it stays dark in the light theme too, like a system toast)
 * with the message and an optional action pill in the brand gradient. With [countdownMillis] a
 * thin gradient line drains along the bottom, showing how long the action stays available.
 */
@Composable
fun EssageSnackbar(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    tone: SnackbarTone = SnackbarTone.Neutral,
    countdownMillis: Long? = null,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = EssageTheme.shapes.l
    val haptics = rememberEssageHaptics()
    val remaining = rememberCountdown(countdownMillis)
    val danger = tone == SnackbarTone.Danger
    val fill = Color(0xF21C1D21)
    val ink = Color(0xFFF7F8F8)

    Box(
        modifier
            .fillMaxWidth()
            .softShadow(shape, EssageTheme.elevation.mid, Color.Black)
            .clip(shape)
            .background(fill)
            .border(1.dp, Color(0x1AFFFFFF), shape)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.l, end = spacing.s, top = spacing.s, bottom = spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            if (danger) {
                Box(
                    Modifier
                        .size(8.dp)
                        .background(EssagePalette.Coral, CircleShape),
                )
            }
            Text(
                text = message,
                style = EssageTheme.typography.label.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = ink,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = spacing.s),
            )
            if (actionLabel != null && onAction != null) {
                Text(
                    text = actionLabel,
                    style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
                    color = EssagePalette.Void,
                    modifier = Modifier
                        .clip(EssageTheme.shapes.pill)
                        .background(EssagePalette.Snow)
                        .clickable(role = Role.Button) {
                            haptics.confirm()
                            onAction()
                        }
                        .padding(horizontal = spacing.m + spacing.xxs, vertical = spacing.s),
                )
            }
        }
        if (countdownMillis != null) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(2.dp)
                    .drawBehind {
                        // Drains toward the start edge: the right in right-to-left (Persian).
                        val w = size.width * remaining()
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - w else 0f
                        drawRect(Color(0x99F7F8F8), topLeft = Offset(x, 0f), size = Size(w, size.height))
                    },
            )
        }
    }
}

/**
 * Fraction of [durationMillis] still left, from 1 down to 0, read lazily so only the draw phase
 * updates. Wall-clock based, so it matches the real undo window even when animations are scaled.
 * With animations removed it stays full.
 */
@Composable
private fun rememberCountdown(durationMillis: Long?): () -> Float {
    val reduced = EssageTheme.reducedMotion
    val fraction = remember(durationMillis) { mutableFloatStateOf(1f) }
    if (durationMillis != null && durationMillis > 0 && !reduced) {
        LaunchedEffect(durationMillis) {
            val start = withFrameMillis { it }
            while (fraction.floatValue > 0f) {
                val now = withFrameMillis { it }
                fraction.floatValue = (1f - (now - start).toFloat() / durationMillis).coerceAtLeast(0f)
            }
        }
    }
    return { fraction.floatValue }
}

/** One message waiting in, or shown by, an [EssageSnackbarHostState]. */
@Stable
class EssageSnackbarData internal constructor(
    val message: String,
    val actionLabel: String?,
    val durationMillis: Long,
    val tone: SnackbarTone,
    private val continuation: CancellableContinuation<Boolean>,
) {
    fun performAction() {
        if (continuation.isActive) continuation.resume(true)
    }

    fun dismiss() {
        if (continuation.isActive) continuation.resume(false)
    }
}

/**
 * Shows one snackbar at a time. A new [show] replaces the one on screen (which then returns
 * false), so a fresh undo never waits behind an old one.
 */
@Stable
class EssageSnackbarHostState {
    var current: EssageSnackbarData? by mutableStateOf(null)
        private set

    private val mutex = Mutex()

    /** Suspends until the snackbar goes away; true if its action was tapped. */
    suspend fun show(
        message: String,
        actionLabel: String? = null,
        durationMillis: Long = SHORT_MILLIS,
        tone: SnackbarTone = SnackbarTone.Neutral,
    ): Boolean {
        current?.dismiss()
        return mutex.withLock {
            try {
                suspendCancellableCoroutine { continuation ->
                    current = EssageSnackbarData(message, actionLabel, durationMillis, tone, continuation)
                }
            } finally {
                current = null
            }
        }
    }

    companion object {
        const val SHORT_MILLIS = 4_000L
        const val LONG_MILLIS = 8_000L
    }
}

/**
 * Where [EssageSnackbarHostState] messages appear. Slides up from the bottom edge on a spring;
 * times out after the message's duration, stretched by the accessibility manager when a screen
 * reader needs longer.
 */
@Composable
fun EssageSnackbarHost(
    state: EssageSnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val data = state.current
    val accessibility = LocalAccessibilityManager.current
    val reduced = EssageTheme.reducedMotion
    // Kept through the exit animation, after the state has already let go of it.
    var shown by remember { mutableStateOf<Pair<EssageSnackbarData, Long>?>(null) }

    val timeout = data?.let {
        accessibility?.calculateRecommendedTimeoutMillis(
            originalTimeoutMillis = it.durationMillis,
            containsIcons = false,
            containsText = true,
            containsControls = it.actionLabel != null,
        ) ?: it.durationMillis
    }
    if (data != null && timeout != null && shown?.first !== data) shown = data to timeout
    LaunchedEffect(data) {
        if (data != null && timeout != null) {
            delay(timeout)
            data.dismiss()
        }
    }

    AnimatedVisibility(
        visible = data != null,
        modifier = modifier,
        enter = slideInVertically(EssageMotion.expressive<IntOffset>().orSnap(reduced)) { it } +
            fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)),
        exit = slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { it } +
            fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)),
    ) {
        val (visible, visibleTimeout) = shown ?: return@AnimatedVisibility
        // Keyed on the instance so a replacing snackbar starts its countdown full, not where the old one stopped.
        key(visible) {
            EssageSnackbar(
                message = visible.message,
                actionLabel = visible.actionLabel,
                onAction = visible::performAction,
                tone = visible.tone,
                countdownMillis = if (visible.actionLabel != null) visibleTimeout else null,
                modifier = Modifier.clickable(onClickLabel = stringResource(R.string.ds_dismiss)) { visible.dismiss() },
            )
        }
    }
}
