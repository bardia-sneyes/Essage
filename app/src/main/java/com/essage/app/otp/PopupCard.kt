package com.essage.app.otp

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.MoneyCard
import com.essage.app.bank.MoneyContent
import com.essage.app.bank.PaymentInfo
import com.essage.app.money.MoneyAsk
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberSweepAngle
import com.essage.core.designsystem.component.softShadow
import com.essage.core.designsystem.component.sweepBorder
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.otp.OtpMatch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


/** What the popup window shows. One window can go from a payment's code to its receipt. */
@Immutable
internal sealed interface PopupContent {
    data class Code(
        val sender: String,
        val code: String,
        /** Copied already when the card comes up ("Auto-copy codes"). */
        val copied: Boolean = false,
        /** The message text; with it the card offers "Not the code?". */
        val body: String? = null,
        /** Set when the code approves a payment whose text Essage could read. */
        val payment: PaymentInfo? = null,
        val bank: BankFace? = null,
    ) : PopupContent

    data class Money(val card: MoneyCard) : PopupContent
}

/** How long this stays up by itself, when the bank doesn't set the end. */
internal val PopupContent.lifeMillis: Long
    get() = when (this) {
        is PopupContent.Code -> AUTO_DISMISS_MS
        // Nothing to copy: read at a glance and gone.
        is PopupContent.Money -> when (card) {
            is MoneyCard.Movement -> if (card.asks) ASK_MS else MOVEMENT_MS
            is MoneyCard.Overnight -> if (card.asks) ASK_MS else SUMMARY_MS
            is MoneyCard.Missed -> ASK_MS
            is MoneyCard.Moved -> SUMMARY_MS
        }
    }

private const val AUTO_DISMISS_MS = 8_000L
/** Still waits to hear what it was for. */
private val MoneyCard.asks: Boolean get() = ask != null && ask?.chosen == null

private const val MOVEMENT_MS = 4_000L
private const val SUMMARY_MS = 6_000L

/** Time to read a payment and tap what it was for; then to see the month so far, or change or split it. */
private const val ASK_MS = 8_000L
private const val AFTER_LABEL_MS = 4_000L

/** A payment's code stays until it ends, but once copied it only blocks the page it goes into. */
private const val AFTER_COPY_MS = 4_000L
private const val FLICK_VELOCITY = -1_200f
private const val SIDE_FLICK_VELOCITY = 1_200f

/** Frames stopped for this long past the clock (another app hid the popup): it is late, go. */
private const val STALLED_MS = 1_000L

internal val PopupShape = RoundedCornerShape(28.dp)

/** Inside the card: a card's padding plus a step, for its 28dp corners; the timer line keeps it too. */
internal val PopupInset = 20.dp

/**
 * The popup card, floating over whatever is on screen: a frosted card ringed by a slowly turning
 * brand-gradient border over a soft glow. It springs down from the top while the digits roll into
 * place one by one. Swipe it up or sideways to put it away; otherwise it leaves by itself.
 *
 * A code has a thin line along the bottom that drains until the card goes. Dragging restarts that
 * clock; copying doesn't. For a payment whose bank says when the code ends, the line counts down to
 * that moment instead, and nothing restarts it. A card about money has no line and goes sooner.
 *
 * The clock runs on the wall clock, so a popup another app kept hidden is gone when it comes back.
 */
@Composable
internal fun PopupCard(
    content: PopupContent,
    onDismissed: () -> Unit,
    onCopy: (String) -> Unit = {},
    /** The user picked another number as the code. */
    onPick: (index: Int, number: OtpMatch) -> Unit = { _, _ -> },
    /** The user said there is no code in this message. */
    onNoCode: () -> Unit = {},
    /** The user said what a movement was for. */
    onLabel: (MoneyAsk, MoneyCategory) -> Unit = { _, _ -> },
    /** "Review": the list of what has no label yet. */
    onReview: () -> Unit = {},
    /** The month's sum after a label, as a line of text. */
    monthOf: suspend (MoneyAsk, MoneyCategory) -> String? = { _, _ -> null },
    /** Everything else that can be said about one movement, in the app. */
    onEdit: (movement: String) -> Unit = {},
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val haptics = rememberEssageHaptics()
    val reducedMotion = EssageTheme.reducedMotion
    val scope = rememberCoroutineScope()
    val code = content as? PopupContent.Code
    // One each, so a code on its way out keeps showing what it showed.
    val states = remember { HashMap<PopupContent, PopupCardState>() }
    val state = states.getOrPut(content) { PopupCardState(content) }
    val deadline = code?.payment?.expiresAtUptime

    val enter = remember { Animatable(if (reducedMotion) 1f else 0f) }
    val dragY = remember { Animatable(0f) }
    val dragX = remember { Animatable(0f) }
    var cardHeight by remember { mutableIntStateOf(0) }
    var cardWidth by remember { mutableIntStateOf(0) }
    // Set while the card flies off.
    var leaving by remember { mutableStateOf<Job?>(null) }
    // Bumped on every touch so the auto-dismiss timer restarts.
    var touches by remember { mutableIntStateOf(0) }
    // 1 -> 0 over the time left before the card leaves by itself.
    val remaining = remember { mutableFloatStateOf(1f) }

    fun dismiss(velocity: Float = 0f) {
        if (leaving != null) return
        leaving = scope.launch {
            if (!reducedMotion) {
                val target = -(cardHeight.toFloat() + 200f)
                dragY.animateTo(target, EssageMotion.release(), initialVelocity = velocity)
            }
            onDismissed()
        }
    }

    /** Off the side it was swiped towards, like a notification. */
    fun dismissSideways(velocity: Float) {
        if (leaving != null) return
        leaving = scope.launch {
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
    LaunchedEffect(content) {
        // The receipt arrived while its code's card was leaving: it stays for that.
        leaving?.let { job ->
            job.cancel()
            leaving = null
            launch { dragX.animateTo(0f, EssageMotion.release()) }
            dragY.animateTo(0f, EssageMotion.release())
        }
    }
    val accessibility = LocalAccessibilityManager.current
    val shownAt = remember(content) { SystemClock.uptimeMillis() }
    // Copying matters to the clock only when the bank's deadline keeps the card up.
    val copiedInTime = deadline != null && state.copied
    LaunchedEffect(content, touches, state.picking, copiedInTime, state.labelled) {
        // The clock waits while the user is choosing.
        if (state.picking) {
            if (deadline == null) remaining.floatValue = 1f
            return@LaunchedEffect
        }
        // Wall time, not frame time: frames stop while another app hides the popup.
        val start = SystemClock.uptimeMillis()
        // Longer when the accessibility settings ask for more time to act on controls.
        fun longEnough(millis: Long) = accessibility?.calculateRecommendedTimeoutMillis(
            millis,
            containsIcons = true,
            containsText = true,
            containsControls = true,
        ) ?: millis
        val leaveAt = when {
            deadline == null -> start + longEnough(if (state.labelled) AFTER_LABEL_MS else content.lifeMillis)
            copiedInTime -> minOf(deadline, start + longEnough(if (code.copied) AUTO_DISMISS_MS else AFTER_COPY_MS))
            else -> deadline
        }
        if (reducedMotion) {
            remaining.floatValue = 1f
            delay(leaveAt - start)
        } else {
            val lineStart = if (deadline == null) start else shownAt
            val lineEnd = deadline ?: leaveAt
            while (true) {
                withFrameMillis { }
                val now = SystemClock.uptimeMillis()
                if (now >= leaveAt + STALLED_MS) {
                    // Back after being hidden: leave at once rather than show a stale code.
                    onDismissed()
                    return@LaunchedEffect
                }
                remaining.floatValue = ((lineEnd - now).toFloat() / (lineEnd - lineStart).coerceAtLeast(1L)).coerceIn(0f, 1f)
                if (now >= leaveAt) break
            }
        }
        dismiss()
    }

    val line = animateFloatAsState(if (code != null) 1f else 0f, EssageMotion.standard<Float>().orSnap(reducedMotion), label = "popupLine")
    val clickLabel = stringResource(
        when {
            code != null -> R.string.inbox_otp_copy_code
            state.exact -> R.string.bank_show_short
            else -> R.string.bank_show_exact
        },
    )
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
                .glow(PopupShape, 34.dp, brush = brand, offsetY = 14.dp, alpha = if (colors.isDark) 0.16f else 0.22f)
                .softShadow(PopupShape, EssageTheme.elevation.high, colors.shadow)
                // The card's face gets its own layer: the turning border and the draining clock
                // redraw every frame, and must not drag the two blurred glows above along.
                .graphicsLayer()
                .background(if (colors.isDark) colors.surface else colors.background, PopupShape)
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
                .sweepBorder(1.5.dp, PopupShape, colors.glowColors, angle = { angle.value }, alpha = { 0.9f })
                .clip(PopupShape)
                .clickable(role = Role.Button, onClickLabel = clickLabel) {
                    if (code == null) {
                        // Short or exact: the whole card is the button. Reading takes time, so the clock starts over.
                        state.exact = !state.exact
                        touches++
                    } else if (!state.picking && !state.copied) {
                        // Copying leaves the clock alone: the code is in hand, the card can go on time.
                        onCopy(state.shown)
                        haptics.confirm()
                        state.copied = true
                    }
                }
                .drawBehind {
                    // A code's clock: a thin brand line draining along the bottom edge.
                    // The spring swings a little past its ends.
                    val lineAlpha = line.value.coerceIn(0f, 1f)
                    if (lineAlpha == 0f) return@drawBehind
                    val h = 3.dp.toPx()
                    val inset = PopupInset.toPx()
                    val track = size.width - inset * 2
                    drawRoundRect(
                        color = colors.content.copy(alpha = 0.08f * lineAlpha),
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
                        alpha = lineAlpha,
                    )
                }
                .padding(start = PopupInset, end = PopupInset, top = PopupInset),
        ) {
            AnimatedContent(
                targetState = content,
                transitionSpec = {
                    (fadeIn(EssageMotion.standard<Float>().orSnap(reducedMotion)) togetherWith fadeOut(EssageMotion.snappy<Float>().orSnap(reducedMotion)))
                        .using(SizeTransform(clip = false) { _, _ -> EssageMotion.standard<IntSize>().orSnap(reducedMotion) })
                },
                label = "popup",
            ) { target ->
                when (target) {
                    is PopupContent.Code -> CodeContent(
                        content = target,
                        state = states.getOrPut(target) { PopupCardState(target) },
                        onTouch = { touches++ },
                        onDismiss = { dismiss() },
                        onCopy = onCopy,
                        onPick = onPick,
                        onNoCode = onNoCode,
                        modifier = Modifier.padding(bottom = spacing.xl),
                    )
                    is PopupContent.Money -> MoneyContent(
                        card = target.card,
                        exact = states[target]?.exact == true,
                        onDismiss = { dismiss() },
                        modifier = Modifier.padding(bottom = PopupInset),
                        state = states.getOrPut(target) { PopupCardState(target) },
                        onLabel = { ask, category ->
                            haptics.confirm()
                            onLabel(ask, category)
                        },
                        monthOf = monthOf,
                        onEdit = { key ->
                            onEdit(key)
                            dismiss()
                        },
                        onReview = {
                            onReview()
                            dismiss()
                        },
                    )
                }
            }
        }
    }
}

/** What the user did with the card so far; a new content starts over. */
@Stable
internal class PopupCardState(content: PopupContent) {
    private val code = content as? PopupContent.Code
    var copied by mutableStateOf(code?.copied ?: false)
    var shown by mutableStateOf(code?.code.orEmpty())
    var picking by mutableStateOf(false)

    /** What a movement was for: filled in already, or tapped here ([labelled]). */
    var label by mutableStateOf((content as? PopupContent.Money)?.card?.ask?.chosen)
    var labelled by mutableStateOf(false)

    /** Amounts are written out in full. */
    var exact by mutableStateOf(false)
}

/** The round close button at the end of a popup's first line. */
@Composable
internal fun PopupClose(onDismiss: () -> Unit) {
    val colors = EssageTheme.colors
    val dismissLabel = stringResource(R.string.inbox_otp_dismiss)
    // A 32dp disc in the 48dp touch minimum.
    Box(
        Modifier
            .clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClickLabel = dismissLabel,
                onClick = onDismiss,
            )
            .semantics { contentDescription = dismissLabel }
            .minimumInteractiveComponentSize()
            .size(32.dp)
            .background(colors.content.copy(alpha = 0.08f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(GlyphType.Close, size = 16.dp, color = colors.contentMuted)
    }
}
