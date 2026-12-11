package com.essage.app.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme

/*
 * Shared elements between destinations. The nav host provides both scopes; anything rendered
 * outside it (previews, the catalog) gets plain modifiers, as does everyone with animations off.
 */

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** The AnimatedContent scope of the current nav destination. */
val LocalNavAnimatedScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

object SharedKeys {
    fun monogram(threadId: Long): String = "thread-$threadId-monogram"

    fun title(threadId: Long): String = "thread-$threadId-title"

    const val SEARCH = "search"

    /** The inbox's New message button and the New message screen it grows into. */
    const val NEW_MESSAGE = "new-message"
}

@OptIn(ExperimentalSharedTransitionApi::class)
private val springBounds = BoundsTransform { _, _ -> EssageMotion.transition() }

/**
 * Same-looking content in both places (a monogram): the element itself flies between them.
 * [content] receives the modifier to put on that element. Not [enabled], it is a plain element:
 * a long list turns it on only for the row being opened, since every shared element costs a
 * little layout work on every scrolled frame.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedElement(key: Any, enabled: Boolean = true, content: @Composable (Modifier) -> Unit) {
    val shared = LocalSharedTransitionScope.current
    val animated = LocalNavAnimatedScope.current
    if (!enabled || shared == null || animated == null || EssageTheme.reducedMotion) {
        content(Modifier)
        return
    }
    val modifier = with(shared) {
        Modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animated,
            boundsTransform = springBounds,
        )
    }
    content(modifier)
}

/**
 * Content that changes style between places (a title at two sizes, a button becoming a field):
 * the bounds travel and the two versions crossfade, scaled to fit while in flight. With
 * [remeasure] this side is laid out at the travelling size instead, so a wide pill keeps its round
 * ends while it grows out of something much narrower.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedBounds(
    key: Any,
    alignment: Alignment = Alignment.CenterStart,
    enabled: Boolean = true,
    remeasure: Boolean = false,
    content: @Composable (Modifier) -> Unit,
) {
    val shared = LocalSharedTransitionScope.current
    val animated = LocalNavAnimatedScope.current
    if (!enabled || shared == null || animated == null || EssageTheme.reducedMotion) {
        content(Modifier)
        return
    }
    val modifier = with(shared) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animated,
            enter = fadeIn(EssageMotion.snappy()),
            exit = fadeOut(EssageMotion.snappy()),
            boundsTransform = springBounds,
            resizeMode = if (remeasure) {
                SharedTransitionScope.ResizeMode.RemeasureToBounds
            } else {
                SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillHeight, alignment)
            },
        )
    }
    content(modifier)
}

/**
 * A container transform: a small surface (a floating button) grows into a whole screen and
 * shrinks back. The bounds travel on the transition spring, clipped to a rounded rect so the
 * button's pill opens into a card that fills the screen. Pass [small] on the button's side: it
 * fades out as soon as it starts to grow and back in only near the end of the shrink, so it is
 * never seen stretched to the screen's size, while the screen holds as it shrinks.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedContainer(key: Any, small: Boolean = false, enabled: Boolean = true, content: @Composable (Modifier) -> Unit) {
    val shared = LocalSharedTransitionScope.current
    val animated = LocalNavAnimatedScope.current
    if (!enabled || shared == null || animated == null || EssageTheme.reducedMotion) {
        content(Modifier)
        return
    }
    val modifier = with(shared) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = animated,
            enter = if (small) {
                fadeIn(tween(durationMillis = 140, delayMillis = 220, easing = EssageMotion.EaseOutQuint))
            } else {
                fadeIn(tween(durationMillis = 160, easing = EssageMotion.EaseOutQuint))
            },
            exit = if (small) {
                fadeOut(tween(durationMillis = 90))
            } else {
                fadeOut(tween(durationMillis = 140, delayMillis = 160))
            },
            boundsTransform = springBounds,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(ContainerShape),
        )
    }
    content(modifier)
}

private val ContainerShape = RoundedCornerShape(28.dp)
