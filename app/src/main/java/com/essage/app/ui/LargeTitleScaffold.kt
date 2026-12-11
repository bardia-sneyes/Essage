package com.essage.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LargeTitle
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import kotlinx.coroutines.launch

/**
 * Hands out staggered first-appearance entrances to the items of one screen. Each key glides in
 * once, the first time it is composed; scrolled back into view later it simply appears.
 */
@Stable
class Stagger internal constructor() {
    private val played = HashSet<Any>()

    /** Fades and lifts this element in, [index] steps after the screen's first element. */
    @Composable
    fun Modifier.enter(key: Any, index: Int): Modifier {
        val appear = rememberEntrance(key, index, play = played.add(key))
        return this.entrance({ appear.value })
    }
}

@Composable
fun rememberStagger(): Stagger = remember { Stagger() }

/**
 * The frame of every pushed screen, the same one the inbox uses: a soft aurora behind a large
 * title that scrolls away under a frosted [GlassTopBar], where a compact title glides in and takes the
 * list back to its top at a tap. The back button floats on the bar. [content] fills a lazy list below the title; [header] sits between
 * the title and the list items (a search field, say). [overlay] is drawn above everything (a
 * snackbar host, a floating button).
 */
@Composable
fun LargeTitleScaffold(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    listState: LazyListState = rememberLazyListState(),
    auroraIntensity: Float = 0.7f,
    imeAware: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    overlay: @Composable BoxScope.() -> Unit = {},
    /** On the list itself, e.g. a gesture over its rows. */
    listModifier: Modifier = Modifier,
    /** Takes the bar's place while set (a selection's bar, say); the two trade places with motion. */
    replacementBar: (@Composable (backdrop: Backdrop, collapse: () -> Float) -> Unit)? = null,
    content: LazyListScope.(Stagger) -> Unit,
) {
    val density = LocalDensity.current
    val spacing = EssageTheme.spacing
    val backdrop = rememberBackdrop()
    val stagger = rememberStagger()
    val scope = rememberCoroutineScope()
    val reduced = EssageTheme.reducedMotion
    val collapseDistance = with(density) { 64.dp.toPx() }
    val collapse by remember(listState) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / collapseDistance).coerceIn(0f, 1f)
            }
        }
    }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 60.dp
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background)
            .then(if (imeAware) Modifier.imePadding() else Modifier),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .backdropSource(backdrop),
        ) {
            AuroraBackground(
                Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .graphicsLayer { translationY = -collapse * 60.dp.toPx() },
                intensity = auroraIntensity,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(listModifier),
                contentPadding = PaddingValues(
                    top = topInset,
                    bottom = bottomInset + FloatingClearance,
                ),
            ) {
                item(key = "large-title", contentType = "title") {
                    LargeTitle(
                        title = title,
                        subtitle = subtitle,
                        collapse = { collapse },
                        modifier = with(stagger) { Modifier.enter("large-title", 0) }
                            .padding(bottom = spacing.s),
                    )
                }
                content(stagger)
            }
        }
        BarSwap(replacement = replacementBar?.let { bar -> { bar(backdrop) { collapse } } }) {
            GlassTopBar(
                title = title,
                collapse = { collapse },
                backdrop = backdrop,
                onTitleClick = { scope.launch { listState.glideToStart(reduced) } },
                navigation = onBack?.let { back -> { GlyphButton(type = GlyphType.Back, label = stringResource(R.string.inbox_back), onClick = back) } },
                actions = actions,
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(spacing.gutter),
            content = overlay,
        )
    }
}

/**
 * A screen's [bar] and the one that takes its place while [replacement] is set: the replacement drops
 * in from above as the bar fades, and lifts away again. It is drawn as it last was while it leaves.
 */
@Composable
fun BarSwap(replacement: (@Composable () -> Unit)?, modifier: Modifier = Modifier, bar: @Composable () -> Unit) {
    val reduced = EssageTheme.reducedMotion
    val last = remember { arrayOfNulls<@Composable () -> Unit>(1) }
    if (replacement != null) last[0] = replacement
    AnimatedContent(
        targetState = replacement != null,
        contentAlignment = Alignment.TopCenter,
        transitionSpec = {
            val entering = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced))
            val leaving = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced))
            if (targetState) {
                (entering + slideInVertically(EssageMotion.standard<IntOffset>().orSnap(reduced)) { -it / 3 }) togetherWith leaving using null
            } else {
                entering togetherWith (leaving + slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { -it / 3 }) using null
            }
        },
        label = "barSwap",
        modifier = modifier,
    ) { replaced ->
        if (replaced) (replacement ?: last[0])?.invoke() else bar()
    }
}

/**
 * Room left under the last item of a list that has something floating over its bottom (a FAB,
 * a snackbar): the 56dp button, the gutter it floats in, and a section gap of air above it.
 */
val FloatingClearance: Dp = 56.dp + 16.dp + 24.dp
