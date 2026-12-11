package com.essage.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * [Accent] is the primary action: brand gradient with a colored glow. [Solid] is a high-contrast
 * pill (white on the dark canvas, ink on the light one). [Outline] is a quiet glass pill.
 */
enum class EssageButtonStyle { Solid, Accent, Outline }

/**
 * A pill. Pressing sinks it to [EssageMotion.PRESS_SCALE] on a spring and dims its glow, so it
 * reacts the instant a finger lands and can be released mid-way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EssageButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: EssageButtonStyle = EssageButtonStyle.Solid,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    /** False when the caller plays a more specific haptic itself (e.g. confirm on send). */
    pressHaptic: Boolean = true,
    /** A secondary action on long-press (e.g. schedule instead of send); [onLongClickLabel] names it. */
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = EssageTheme.shapes.pill
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "press",
    )

    val onFace = when (style) {
        EssageButtonStyle.Solid -> colors.background
        EssageButtonStyle.Accent -> colors.onAccent
        EssageButtonStyle.Outline -> colors.content
    }
    // The press dims the glow through a lambda read at draw time, so a press never recomposes the
    // button or rebuilds the glow; the modifier is kept until the style, theme or enabled state changes.
    val face = remember(style, colors, shape, enabled) {
        when (style) {
            EssageButtonStyle.Solid -> Modifier.background(colors.content, shape)
            EssageButtonStyle.Accent -> Modifier
                .glow(shape, 18.dp, brush = colors.brand, offsetY = 6.dp) {
                    if (enabled) 0.3f * (1f - press * 0.5f) else 0f
                }
                .background(colors.brand, shape)
                .gradientBorder(1.dp, TopSheen, shape)
            EssageButtonStyle.Outline -> Modifier.glass(shape, colors)
        }
    }

    Row(
        modifier = modifier
            .graphicsLayer {
                val s = 1f - (1f - EssageMotion.PRESS_SCALE) * press
                scaleX = s
                scaleY = s
                alpha = if (enabled) 1f else 0.45f
            }
            .then(face)
            .clip(shape)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick?.let { action ->
                    {
                        haptics.longPress()
                        action()
                    }
                },
            ) {
                if (pressHaptic) haptics.press()
                onClick()
            }
            .heightIn(min = 48.dp)
            .padding(horizontal = spacing.xl - spacing.xxs, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.s, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides onFace) {
            leading?.invoke()
            Text(
                text = text,
                style = EssageTheme.typography.label.copy(
                    fontSize = 15.sp,
                    fontFamily = EssageTheme.typography.fonts.semiBold,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = onFace,
                maxLines = 1,
            )
        }
    }
}

/** The light catching the top edge of a gradient fill. */
internal val TopSheen = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.04f)))

/**
 * The floating primary action: a brand-gradient pill with a glow. While [expanded] it shows its
 * [text]; collapsed (say, while a list scrolls) it morphs into a round icon-only button, the
 * label folding away on a spring.
 *
 * It can turn into another action in place: a changed [glyph] spins in as the old one spins out, and
 * a changed [text] rolls over while the pill stretches to fit it. Each change of [nudge] (a count
 * this button acts on, say) gives it a small bounce. Not [enabled], it dims and takes no taps.
 */
@Composable
fun EssageFab(
    text: String,
    glyph: GlyphType,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    nudge: Int = 0,
) {
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.pill
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "fabPress",
    )
    val strength by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.45f,
        animationSpec = EssageMotion.standard<Float>().orSnap(reduced),
        label = "fabEnabled",
    )
    val bounce = remember { Animatable(0f) }
    val nudged = remember { intArrayOf(nudge) }
    LaunchedEffect(nudge) {
        if (nudged[0] == nudge) return@LaunchedEffect
        nudged[0] = nudge
        // Thrown from where it is, so quick changes add up instead of starting over.
        if (!reduced) bounce.animateTo(0f, EssageMotion.bouncy(), initialVelocity = NUDGE_VELOCITY)
    }
    Row(
        modifier = modifier
            .graphicsLayer {
                val s = (1f - (1f - 0.94f) * press) * (1f + bounce.value)
                scaleX = s
                scaleY = s
                alpha = strength
                // No offscreen buffer: it would cut the glow off at the button's bounds while dimmed.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .glow(shape, 22.dp, brush = colors.brand, offsetY = 10.dp, alpha = 0.32f)
            .background(colors.brand, shape)
            .gradientBorder(1.dp, TopSheen, shape)
            .clip(shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button) {
                haptics.press()
                onClick()
            }
            // Collapsed, the label is not composed, so the icon-only button needs its name spoken.
            .semantics { if (!expanded) contentDescription = text }
            .animateContentSize(EssageMotion.standard<IntSize>().orSnap(reduced))
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        AnimatedContent(
            targetState = glyph,
            transitionSpec = {
                (fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) + scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.4f)) togetherWith
                    (fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) + scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.4f)) using null
            },
            contentAlignment = Alignment.Center,
            label = "fabGlyph",
        ) { shown ->
            val turn by transition.animateFloat(
                transitionSpec = { EssageMotion.expressive<Float>().orSnap(reduced) },
                label = "fabGlyphTurn",
            ) { state ->
                when (state) {
                    EnterExitState.PreEnter -> -90f
                    EnterExitState.Visible -> 0f
                    EnterExitState.PostExit -> 90f
                }
            }
            Glyph(shown, color = colors.onAccent, size = 24.dp, modifier = Modifier.graphicsLayer { rotationZ = turn })
        }
        if (expanded) {
            AnimatedContent(
                targetState = text,
                // The pill animates to the new width itself ([animateContentSize]): no second size spring here.
                transitionSpec = { roll(up = true, reduced = reduced) using null },
                contentAlignment = Alignment.CenterStart,
                label = "fabText",
                modifier = Modifier.padding(start = 10.dp, end = 6.dp),
            ) { label ->
                Text(
                    text = label,
                    style = EssageTheme.typography.label.copy(
                        fontSize = 15.sp,
                        fontFamily = EssageTheme.typography.fonts.semiBold,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.onAccent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** How hard a nudge throws the button, in scale per second: it peaks about 5% larger. */
private const val NUDGE_VELOCITY = 2.4f
