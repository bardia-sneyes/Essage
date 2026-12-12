package com.essage.app.otp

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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.app.R
import com.essage.app.bank.BankIcon
import com.essage.app.bank.PaymentLine
import com.essage.core.designsystem.component.CodeText
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.avatarBrush
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.OtpMatch


/** The digits start rolling once the card has mostly landed. */
internal const val ROLL_DELAY_MS = 180L

/** The popup with a one-time code: see [PopupCard]. */
@Composable
internal fun OtpCard(
    sender: String,
    code: String,
    initiallyCopied: Boolean,
    onCopy: (String) -> Unit,
    onDismissed: () -> Unit,
    body: String? = null,
) {
    PopupCard(
        content = remember(sender, code, initiallyCopied, body) { PopupContent.Code(sender, code, copied = initiallyCopied, body = body) },
        onDismissed = onDismissed,
        onCopy = onCopy,
    )
}

/**
 * Who sent the code, the code and its copy button. Tapping the card copies with a haptic and the
 * hint pill morphs into a gradient "Copied" with a popping check. A payment's code says what it
 * pays for first.
 */
@Composable
internal fun CodeContent(
    content: PopupContent.Code,
    state: PopupCardState,
    onTouch: () -> Unit,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onPick: (index: Int, number: OtpMatch) -> Unit,
    onNoCode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    val body = content.body
    val payment = content.payment
    val numbers = remember(body) { if (body == null) emptyList() else OtpDetector.numbers(body) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            if (content.bank != null) BankIcon(content.bank) else SenderIcon(content.sender)
            Column(Modifier.weight(1f)) {
                Text(
                    text = content.bank?.name ?: content.sender,
                    style = type.bodyStrong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(
                            when {
                                payment == null -> R.string.inbox_otp_verification_code
                                payment.payee != null -> R.string.bank_payment_code
                                else -> R.string.bank_transfer_code
                            },
                        ),
                        style = type.detail,
                        color = colors.contentMuted,
                        maxLines = 1,
                    )
                    // "Not the code?" rides the caption line instead of taking a row of its own.
                    if (numbers.isNotEmpty() && !state.picking) {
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
                                    state.picking = true
                                    onTouch()
                                }
                                .padding(vertical = spacing.xxs),
                        )
                    }
                }
            }
            PopupClose(onDismiss)
        }
        payment?.let { PaymentLine(it, state.exact) { state.exact = !state.exact } }
        if (state.picking && body != null) {
            CodePickPanel(
                body = body,
                numbers = numbers,
                selected = numbers.indexOfFirst { it.code == state.shown }.takeIf { it >= 0 },
                onPick = { index, number ->
                    state.shown = number.code
                    state.picking = false
                    onTouch()
                    onPick(index, number)
                    // They chose it to use it: copy it for them.
                    onCopy(number.code)
                    haptics.confirm()
                    state.copied = true
                },
                onNoCode = {
                    onNoCode()
                    onDismiss()
                },
                compact = true,
            )
        } else {
            // The code and its copy button share one row: the card stays short.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                FittedCode(state.shown, Modifier.weight(1f))
                CopyPill(copied = state.copied)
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
internal fun SenderIcon(sender: String) {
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
