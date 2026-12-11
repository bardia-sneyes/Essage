package com.essage.app.ui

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
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LargeTitle
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageTheme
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
                modifier = Modifier.fillMaxSize(),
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
        GlassTopBar(
            title = title,
            collapse = { collapse },
            backdrop = backdrop,
            onTitleClick = { scope.launch { listState.glideToStart(reduced) } },
            navigation = onBack?.let { back -> { GlyphButton(type = GlyphType.Back, label = stringResource(R.string.inbox_back), onClick = back) } },
            actions = actions,
        )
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
 * Room left under the last item of a list that has something floating over its bottom (a FAB,
 * a snackbar): the 56dp button, the gutter it floats in, and a section gap of air above it.
 */
val FloatingClearance: Dp = 56.dp + 16.dp + 24.dp
