package com.essage.app.otp

import androidx.compose.ui.res.stringResource
import com.essage.app.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.component.CodeText
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.avatarBrush
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberSweepAngle
import com.essage.core.designsystem.component.softShadow
import com.essage.core.designsystem.component.sweepBorder
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.OtpMatch
import android.os.SystemClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val AUTO_DISMISS_MS = 8_000L
private const val FLICK_VELOCITY = -1_200f
private const val SIDE_FLICK_VELOCITY = 1_200f

/** Frames stopped for this long past the clock (another app hid the popup): it is late, go. */
private const val STALLED_MS = 1_000L

/** The digits start rolling once the card has mostly landed. */
private const val ROLL_DELAY_MS = 180L

private val CardShape = RoundedCornerShape(28.dp)

/** Inside the code card: a card's padding plus a step, for its 28dp corners; the timer line keeps it too. */
private val OtpInset = 20.dp

/**
 * The code popup, floating over whatever is on screen: a frosted card ringed by a slowly turning
 * brand-gradient border over a soft glow. It springs down from the top while the digits roll into
 * place one by one. Tapping copies with a haptic and the hint pill morphs into a gradient
 * "Copied" with a popping check. Swipe it up or sideways to put it away; otherwise a thin line
 * along the bottom drains until it leaves by itself. Dragging restarts the clock; copying doesn't.
 * The clock runs on the wall clock, so a popup another app kept hidden is gone when it comes back.
 */
@Composable
internal fun OtpCard(
    sender: String,
    code: String,
    initiallyCopied: Boolean,
    onCopy: (String) -> Unit,
    onDismissed: () -> Unit,
    /** The message text; with it the card offers "Not the code?". */
    body: String? = null,
    /** The user picked another number as the code. */
    onPick: (index: Int, number: OtpMatch) -> Unit = { _, _ -> },
    /** The user said there is no code in this message. */
    onNoCode: () -> Unit = {},
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    val reducedMotion = EssageTheme.reducedMotion
    val scope = rememberCoroutineScope()

    val enter = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val dragY = remember { Animatable(0f) }
    val dragX = remember { Animatable(0f) }
    var cardHeight by remember { mutableIntStateOf(0) }
    var cardWidth by remember { mutableIntStateOf(0) }
    var copied by remember { mutableStateOf(initiallyCopied) }
    var shown by remember { mutableStateOf(code) }
    var picking by remember { mutableStateOf(false) }
    val numbers = remember(body) { if (body == null) emptyList() else OtpDetector.numbers(body) }
    var dismissing by remember { mutableStateOf(false) }
    // Bumped on every touch so the auto-dismiss timer restarts.
    var touches by remember { mutableIntStateOf(0) }
    // 1 -> 0 over the time left before the card leaves by itself.
    val remaining = remember { mutableFloatStateOf(1f) }

    fun dismiss(velocity: Float = 0f) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            if (!reducedMotion) {
                val target = -(cardHeight.toFloat() + 200f)
                dragY.animateTo(target, EssageMotion.release(), initialVelocity = velocity)
            }
            onDismissed()
        }
    }

    /** Off the side it was swiped towards, like a notification. */
    fun dismissSideways(velocity: Float) {
        if (dismissing) return
        dismissing = true
        scope.launch {
            if (!reducedMotion) {
                val towardsRight = if (velocity != 0f) velocity > 0f else dragX.value > 0f
                val target = (cardWidth.toFloat() + 200f) * if (towardsRight) 1f else -1f
                dragX.animateTo(target, EssageMotion.release(), initialVelocity = velocity)
            }
            onDismissed()
        }
    }

    LaunchedEffect(Unit) {
        if (!reducedMotion) {
            // A code often wakes Essage from cold: the first frames of a fresh window come late,
            // and a spring started before them would jump. Start once frames flow.
            withFrameMillis { }
            withFrameMillis { }
            enter.animateTo(1f, EssageMotion.expressive())
        }
    }
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(touches, picking) {
        // The clock waits while the user is choosing.
        if (picking) {
            remaining.floatValue = 1f
            return@LaunchedEffect
        }
        // Longer when the accessibility settings ask for more time to act on controls.
        val total = accessibility?.calculateRecommendedTimeoutMillis(
            AUTO_DISMISS_MS,
            containsIcons = true,
            containsText = true,
            containsControls = true,
        ) ?: AUTO_DISMISS_MS
        if (reducedMotion) {
            remaining.floatValue = 1f
            delay(total)
        } else {
            // Wall time, not frame time: frames stop while another app hides the popup.
            val start = SystemClock.uptimeMillis()
            while (true) {
                withFrameMillis { }
                val elapsed = SystemClock.uptimeMillis() - start
                if (elapsed >= total + STALLED_MS) {
                    // Back after being hidden: leave at once rather than show a stale code.
                    onDismissed()
                    return@LaunchedEffect
                }
                remaining.floatValue = (1f - elapsed.toFloat() / total).coerceIn(0f, 1f)
                if (elapsed >= total) break
            }
        }
        dismiss()
    }

    val angle = rememberSweepAngle(periodMillis = 5_000)
    val brand = colors.brand

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.gutter, vertical = spacing.s),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    cardHeight = it.height
                    cardWidth = it.width
                }
                .graphicsLayer {
                    val e = enter.value
                    // A short drop: the window is only as tall as the card, so anything further would be cut
                    // off at its top edge mid-flight.
                    translationY = dragY.value - (1f - e) * 16.dp.toPx()
                    translationX = dragX.value
                    val scale = 0.9f + 0.1f * e
                    scaleX = scale
                    scaleY = scale
                    val side = if (cardWidth > 0) (kotlin.math.abs(dragX.value) / cardWidth).coerceIn(0f, 1f) else 0f
                    alpha = e.coerceIn(0f, 1f) * (1f - side * 0.8f)
                    // Fade without an offscreen buffer, which would square off the glow.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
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
                            scope.launch { dragY.animateTo(0f, EssageMotion.release(), initialVelocity = velocity) }
                        }
                    },
                )
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta -> scope.launch { dragX.snapTo(dragX.value + delta) } },
                    onDragStarted = { touches++ },
                    onDragStopped = { velocity ->
                        if (kotlin.math.abs(dragX.value) > cardWidth * 0.35f || kotlin.math.abs(velocity) > SIDE_FLICK_VELOCITY) {
                            dismissSideways(velocity)
                        } else {
                            touches++
                            scope.launch { dragX.animateTo(0f, EssageMotion.release(), initialVelocity = velocity) }
                        }
                    },
                )
                .glow(CardShape, 34.dp, brush = brand, offsetY = 14.dp, alpha = if (colors.isDark) 0.16f else 0.22f)
                .softShadow(CardShape, EssageTheme.elevation.high, colors.shadow)
                // The card's face gets its own layer: the turning border and the draining clock
                // redraw every frame, and must not drag the two blurred glows above along.
                .graphicsLayer()
                .background(if (colors.isDark) colors.surface else colors.background, CardShape)
                .drawBehind {
                    // A faint gray light pooling in the card's top corner.
                    drawRect(
                        Brush.radialGradient(
                            listOf(colors.glowMid.copy(alpha = if (colors.isDark) 0.16f else 0.08f), Color.Transparent),
                            center = Offset(size.width * 0.15f, 0f),
                            radius = size.width * 0.7f,
                        ),
                    )
                }
                .sweepBorder(1.5.dp, CardShape, colors.glowColors, angle = { angle.value }, alpha = { 0.9f })
                .clip(CardShape)
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.inbox_otp_copy_code)) {
                    if (picking) {
                        // taps while choosing belong to the picker
                    } else if (!copied) {
                        // Copying leaves the clock alone: the code is in hand, the card can go on time.
                        onCopy(shown)
                        haptics.confirm()
                        copied = true
                    }
                }
                .drawBehind {
                    // The auto-dismiss clock: a thin brand line draining along the bottom edge.
                    val h = 3.dp.toPx()
                    val inset = OtpInset.toPx()
                    val track = size.width - inset * 2
                    drawRoundRect(
                        color = colors.content.copy(alpha = 0.08f),
                        topLeft = Offset(inset, size.height - h - 10.dp.toPx()),
                        size = Size(track, h),
                        cornerRadius = CornerRadius(h),
                    )
                    // It drains toward the start edge: the right in right-to-left, as text reads.
                    val left = track * remaining.floatValue
                    drawRoundRect(
                        brush = brand,
                        topLeft = Offset(
                            if (layoutDirection == LayoutDirection.Rtl) inset + track - left else inset,
                            size.height - h - 10.dp.toPx(),
                        ),
                        size = Size(left, h),
                        cornerRadius = CornerRadius(h),
                    )
                }
                .padding(start = OtpInset, end = OtpInset, top = OtpInset, bottom = spacing.xl),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
                val dismissLabel = stringResource(R.string.inbox_otp_dismiss)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.m),
                ) {
                    SenderIcon(sender)
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = sender,
                            style = type.bodyStrong,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.inbox_otp_verification_code),
                                style = type.detail,
                                color = colors.contentMuted,
                                maxLines = 1,
                            )
                            // "Not the code?" rides the caption line instead of taking a row of its own.
                            if (numbers.isNotEmpty() && !picking) {
                                Text(
                                    text = " · ",
                                    style = type.detail,
                                    color = colors.contentMuted,
                                )
                                Text(
                                    text = stringResource(R.string.inbox_otp_not_the_code),
                                    style = type.detail.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable(role = Role.Button) {
                                            picking = true
                                            touches++
                                        }
                                        .padding(vertical = spacing.xxs),
                                )
                            }
                        }
                    }
                    // A 32dp disc in the 48dp touch minimum.
                    Box(
                        Modifier
                            .clickable(
                                interactionSource = null,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = dismissLabel,
                            ) { dismiss() }
                            .semantics { contentDescription = dismissLabel }
                            .minimumInteractiveComponentSize()
                            .size(32.dp)
                            .background(colors.content.copy(alpha = 0.08f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Glyph(GlyphType.Close, size = 16.dp, color = colors.contentMuted)
                    }
                }
                if (picking && body != null) {
                    CodePickPanel(
                        body = body,
                        numbers = numbers,
                        selected = numbers.indexOfFirst { it.code == shown }.takeIf { it >= 0 },
                        onPick = { index, number ->
                            shown = number.code
                            picking = false
                            touches++
                            onPick(index, number)
                            // They chose it to use it: copy it for them.
                            onCopy(number.code)
                            haptics.confirm()
                            copied = true
                        },
                        onNoCode = {
                            onNoCode()
                            dismiss()
                        },
                        compact = true,
                    )
                } else {
                    // The code and its copy button share one row: the card stays short.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(spacing.m),
                    ) {
                        FittedCode(shown, Modifier.weight(1f))
                        CopyPill(copied = copied)
                    }
                }
            }
        }
    }
}

/**
 * The code as large as the space beside the copy button allows: 40sp, shrinking for long codes
 * (and large text settings) down to 24sp, past which it scrolls.
 */
@Composable
private fun FittedCode(code: String, modifier: Modifier = Modifier) {
    val base = EssageTheme.typography.code.copy(fontSize = 40.sp, lineHeight = 46.sp)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        // A little air before the copy button; glyph edges overhang their measured box.
        val available = constraints.maxWidth * 0.94f
        val style = remember(code, available, base) {
            // CodeText's own extras: 2dp between digits and a gap in the middle of 6 and 8 digit codes.
            fun width(candidate: TextStyle): Float = with(density) {
                val text = measurer.measure(code, candidate, softWrap = false, maxLines = 1).size.width
                val gaps = 2.dp.toPx() * (code.length - 1)
                val split = if (code.length == 6 || code.length == 8) candidate.lineHeight.toPx() * 0.28f else 0f
                text + gaps + split
            }
            val full = width(base)
            if (full <= available) {
                base
            } else {
                val scale = (available / full).coerceAtLeast(MIN_CODE_SP / 40f)
                base.copy(fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
            }
        }
        // Scrolls only when even the smallest size overflows, so a sideways swipe on a code that
        // fits puts the card away instead of being taken by the scroll.
        val overflows = remember(style, available) {
            with(density) {
                measurer.measure(code, style, softWrap = false, maxLines = 1).size.width + 2.dp.toPx() * (code.length - 1)
            } > available
        }
        CodeText(
            code = code,
            delayMillis = ROLL_DELAY_MS,
            style = style,
            modifier = if (overflows) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
        )
    }
}

private const val MIN_CODE_SP = 24f

/** An app-icon-like tile for the sender: a rounded square in the sender's gray. */
@Composable
private fun SenderIcon(sender: String) {
    val letter = sender.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "#"
    Box(
        Modifier
            .size(40.dp)
            .background(avatarBrush(sender), RoundedCornerShape(12.dp))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.35f), Color.Transparent)), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = letter,
            style = EssageTheme.typography.title.copy(fontFamily = EssageTheme.typography.fonts.bold, fontWeight = FontWeight.Bold),
            color = Color.White,
        )
    }
}

/** "Copy" on glass, morphing into a sheen "Copied" with a check that pops in. Sized to its label, beside the code. */
@Composable
private fun CopyPill(copied: Boolean) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val shape = EssageTheme.shapes.pill
    AnimatedContent(
        targetState = copied,
        transitionSpec = {
            (fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) + scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.85f))
                .togetherWith(fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) + scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 1.05f))
        },
        contentAlignment = Alignment.Center,
        label = "otpCopied",
    ) { isCopied ->
        Row(
            Modifier
                .heightIn(min = 40.dp)
                .then(
                    if (isCopied) {
                        Modifier
                            .glow(shape, 14.dp, brush = colors.brand, offsetY = 4.dp, alpha = 0.3f)
                            .background(colors.brand, shape)
                    } else {
                        Modifier.background(colors.content.copy(alpha = 0.07f), shape)
                    },
                )
                .padding(horizontal = EssageTheme.spacing.chipH),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.xs + EssageTheme.spacing.xxs, Alignment.CenterHorizontally),
        ) {
            if (isCopied) {
                val pop = remember { Animatable(if (reduced) 1f else 0f) }
                LaunchedEffect(Unit) { pop.animateTo(1f, EssageMotion.bouncy()) }
                Glyph(
                    GlyphType.Check,
                    size = 18.dp,
                    color = colors.onAccent,
                    modifier = Modifier.graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                        rotationZ = (1f - pop.value) * -30f
                    },
                )
                Text(
                    stringResource(R.string.inbox_otp_copied),
                    // Said when it happens, so a screen reader hears that the code is on the clipboard.
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = EssageTheme.typography.label.copy(fontSize = 15.sp, fontFamily = EssageTheme.typography.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                    color = colors.onAccent,
                )
            } else {
                Glyph(GlyphType.Copy, size = 17.dp, color = colors.content)
                Text(
                    stringResource(R.string.inbox_notif_copy),
                    style = EssageTheme.typography.label.copy(fontSize = 15.sp, fontFamily = EssageTheme.typography.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                    color = colors.content,
                )
            }
        }
    }
}
