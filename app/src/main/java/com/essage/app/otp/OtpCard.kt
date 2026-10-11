package com.essage.app.otp

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.CodeText
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val AUTO_DISMISS_MS = 8_000L
private const val AFTER_COPY_DISMISS_MS = 1_800L
private const val FLICK_VELOCITY = -1_200f

/**
 * Sender and code, nothing else. Springs in from the top, tap copies with a haptic and a
 * "copied" morph, flick up to dismiss, and leaves by itself after a few seconds.
 */
@Composable
internal fun OtpCard(
    sender: String,
    code: String,
    initiallyCopied: Boolean,
    onCopy: () -> Unit,
    onDismissed: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val stroke = EssageTheme.stroke
    val haptics = rememberEssageHaptics()
    val reducedMotion = EssageTheme.reducedMotion
    val scope = rememberCoroutineScope()

    val enter = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val dragY = remember { Animatable(0f) }
    var cardHeight by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(initiallyCopied) }
    var dismissing by remember { mutableStateOf(false) }
    // Bumped on every touch so the auto-dismiss timer restarts.
    var touches by remember { mutableIntStateOf(0) }

    fun dismiss(velocity: Float = 0f) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            if (!reducedMotion) {
                val target = -(cardHeight.toFloat() + 200f)
                dragY.animateTo(target, EssageMotion.snappy(), initialVelocity = velocity)
            }
            onDismissed()
        }
    }

    LaunchedEffect(Unit) {
        if (!reducedMotion) enter.animateTo(1f, EssageMotion.expressive())
    }
    LaunchedEffect(touches, copied) {
        delay(if (copied) AFTER_COPY_DISMISS_MS else AUTO_DISMISS_MS)
        dismiss()
    }

    val borderColor by animateColorAsState(
        targetValue = if (copied) colors.accent else colors.line,
        animationSpec = EssageMotion.snappy(),
        label = "otpBorder",
    )

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.l, vertical = spacing.s),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { cardHeight = it.height }
                .graphicsLayer {
                    val e = enter.value
                    translationY = dragY.value - (1f - e) * (cardHeight + 40f)
                    val scale = 0.92f + 0.08f * e
                    scaleX = scale
                    scaleY = scale
                    alpha = e.coerceIn(0f, 1f)
                }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { delta ->
                        // Free upwards, heavy resistance downwards.
                        val next = dragY.value + if (dragY.value + delta > 0f) delta * 0.25f else delta
                        scope.launch { dragY.snapTo(next) }
                    },
                    onDragStarted = { touches++ },
                    onDragStopped = { velocity ->
                        if (dragY.value < -cardHeight * 0.3f || velocity < FLICK_VELOCITY) {
                            dismiss(velocity)
                        } else {
                            touches++
                            scope.launch { dragY.animateTo(0f, EssageMotion.expressive(), initialVelocity = velocity) }
                        }
                    },
                )
                .drawBehind {
                    // Hard, unblurred offset shadow: the brutalist stand-in for elevation.
                    val o = stroke.shadowOffset.toPx()
                    drawRect(colors.line, topLeft = Offset(o, o), size = Size(size.width, size.height))
                }
                .background(colors.surface)
                .border(stroke.heavy, borderColor)
                .clickable(role = Role.Button, onClickLabel = "Copy code") {
                    if (!copied) {
                        onCopy()
                        haptics.confirm()
                        copied = true
                    }
                    touches++
                }
                .padding(spacing.l),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(colors.accent)
                            .border(stroke.hairline, colors.line),
                    )
                    Box(Modifier.width(spacing.s))
                    Text(
                        text = sender.uppercase(),
                        style = EssageTheme.typography.label,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .clickable(role = Role.Button, onClickLabel = "Dismiss") { dismiss() }
                            .padding(spacing.xs),
                    ) {
                        Glyph(GlyphType.Close, size = 18.dp, color = colors.contentMuted)
                    }
                }
                CodeText(code = code, modifier = Modifier.horizontalScroll(rememberScrollState()))
                AnimatedContent(
                    targetState = copied,
                    transitionSpec = {
                        (fadeIn(EssageMotion.snappy()) + scaleIn(EssageMotion.expressive(), initialScale = 0.8f))
                            .togetherWith(fadeOut(EssageMotion.snappy()))
                    },
                    label = "otpCopied",
                ) { isCopied ->
                    if (isCopied) {
                        Tag(text = "Copied", accent = true)
                    } else {
                        Text(
                            text = "TAP TO COPY",
                            style = EssageTheme.typography.label,
                            color = colors.contentMuted,
                        )
                    }
                }
            }
        }
    }
}
