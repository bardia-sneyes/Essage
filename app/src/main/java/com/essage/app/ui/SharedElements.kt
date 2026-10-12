package com.essage.app.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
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
 * the bounds travel and the two versions crossfade, scaled to fit while in flight.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedBounds(
    key: Any,
    alignment: Alignment = Alignment.CenterStart,
    enabled: Boolean = true,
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
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillHeight, alignment),
        )
    }
    content(modifier)
}
