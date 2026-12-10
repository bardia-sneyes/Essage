package com.essage.core.designsystem.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * Motion is spring based so every animation can be interrupted mid-flight and retargeted.
 *
 * Compose already scales all animations by the system "animator duration scale", so with
 * "Remove animations" turned on they finish instantly. [EssageTheme.reducedMotion] is for the
 * extra cases where we should skip motion entirely, such as looping or decorative effects.
 */
object EssageMotion {
    /** Presses, toggles, small state changes. Fast with no visible overshoot. */
    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 1400f)

    /** Layout and content changes. */
    fun <T> standard(): SpringSpec<T> = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)

    /** Moments worth noticing, such as the OTP card arriving. A little overshoot. */
    fun <T> expressive(): SpringSpec<T> = spring(dampingRatio = 0.62f, stiffness = 520f)

    /** Playful pops (a badge, a check mark): clear overshoot, settles fast. */
    fun <T> bouncy(): SpringSpec<T> = spring(dampingRatio = 0.5f, stiffness = 700f)

    /** Entrances: elements gliding into place, Framer-style. */
    fun <T> entrance(): SpringSpec<T> = spring(dampingRatio = 0.82f, stiffness = 260f)

    /** Theme switches and other full-screen color changes. */
    fun <T> crossfade(): FiniteAnimationSpec<T> = tween(durationMillis = 260, easing = EaseOutQuint)

    /** Screen-to-screen moves and shared elements: softer, so travelling bounds read clearly. */
    fun <T> transition(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 420f)

    /** Something a finger lets go of: carries the fling's speed, settles without wobble. */
    fun <T> release(): SpringSpec<T> = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)

    /** How far a pressed control shrinks. */
    const val PRESS_SCALE = 0.96f

    /** How far a pressed icon-sized disc shrinks: deeper than [PRESS_SCALE] so a small target visibly gives. */
    const val ICON_PRESS_SCALE = 0.92f

    /** Delay between neighbours in a staggered entrance, and how many of them get one. */
    const val STAGGER_MILLIS = 38L
    const val STAGGER_LIMIT = 12

    /** One loop of the background aurora drift. */
    const val AURORA_MILLIS = 18_000

    val EaseOutQuint = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
}

/** [this] normally; an instant jump when the user removed animations ([EssageTheme.reducedMotion]). */
fun <T> FiniteAnimationSpec<T>.orSnap(reducedMotion: Boolean): FiniteAnimationSpec<T> =
    if (reducedMotion) snap() else this
