package com.essage.app.ui

import android.view.WindowManager
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Where an [EssageSheet] is: [progress] 0 (gone) to 1 (up), the finger's drag and the back
 * gesture's progress. Made by [rememberEssageSheetState], which drives it from `visible`.
 */
@Stable
class EssageSheetState internal constructor(shown: Boolean) {
    internal var target by mutableStateOf(shown)
    internal val progress = Animatable(if (shown) 1f else 0f)
    internal val back = Animatable(0f)
    internal var dragPx by mutableFloatStateOf(0f)

    /** Up, rising, or still sliding away: the sheet must stay composed. */
    val onScreen: Boolean by derivedStateOf { target || progress.value > 0f }
}

/** Rises on the transition spring when [visible] turns true and slides away when it turns false. */
@Composable
fun rememberEssageSheetState(visible: Boolean): EssageSheetState {
    val reduced = EssageTheme.reducedMotion
    val state = remember { EssageSheetState(shown = visible && reduced) }
    state.target = visible
    LaunchedEffect(visible) {
        if (visible) {
            state.dragPx = 0f
            state.back.snapTo(0f)
        }
        state.progress.animateTo(if (visible) 1f else 0f, EssageMotion.transition<Float>().orSnap(reduced))
    }
    return state
}

/**
 * The app's one bottom sheet, over a scrim, filling this box's bottom edge. It rises on a spring,
 * slides away when closed, follows a finger dragging it down (let go past a third of its height,
 * or flick, to close) and shrinks toward the bottom as the back gesture is drawn, closing if it
 * completes. A tap on the scrim closes it too. Frosted glass over [backdrop] when given, else a
 * raised surface. [content] sits under the handle, inside the sheet's padding.
 */
@Composable
fun BoxScope.EssageSheet(
    state: EssageSheetState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!state.onScreen) return
    val reduced = EssageTheme.reducedMotion
    val colors = EssageTheme.colors
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val flingPx = with(LocalDensity.current) { 1_200.dp.toPx() }

    PredictiveBackHandler(enabled = state.target) { events ->
        try {
            events.collect { event -> state.back.snapTo(event.progress) }
            currentOnDismiss()
        } catch (e: CancellationException) {
            // The gesture was let go before the end: settle back up.
            scope.launch { state.back.animateTo(0f, EssageMotion.release<Float>().orSnap(reduced)) }
            throw e
        }
    }

    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = (state.progress.value * (1f - 0.4f * state.back.value)).coerceIn(0f, 1f) }
            .background(colors.scrim.copy(alpha = colors.scrim.alpha * 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { currentOnDismiss() },
    )

    var heightPx by remember { mutableIntStateOf(0) }
    val drag = rememberDraggableState { delta ->
        // Down follows the finger; up gives a little, then holds.
        val next = state.dragPx + if (state.dragPx + delta < 0f) delta * 0.25f else delta
        state.dragPx = next.coerceAtLeast(-heightPx * 0.04f)
    }
    val sheet = modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .onSizeChanged { heightPx = it.height }
        .graphicsLayer {
            val back = state.back.value
            translationY = (1f - state.progress.value) * size.height + state.dragPx + back * 16.dp.toPx()
            val scale = 1f - 0.06f * back
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(0.5f, 1f)
        }
        .draggable(
            state = drag,
            orientation = Orientation.Vertical,
            enabled = state.target,
            onDragStopped = { velocity ->
                if (state.dragPx > heightPx / 3f || velocity > flingPx) {
                    currentOnDismiss()
                } else {
                    animate(state.dragPx, 0f, animationSpec = EssageMotion.release<Float>().orSnap(reduced)) { value, _ ->
                        state.dragPx = value
                    }
                }
            },
        )
        // Taps on the sheet itself don't reach the scrim.
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    SheetSurface(sheet, backdrop, content)
}

/**
 * A sheet's look without its motion: the top-rounded surface, the handle and the padding. Also
 * what screenshots of a sheet's content draw.
 */
@Composable
fun SheetSurface(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val inner: @Composable () -> Unit = {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = spacing.sheetPadding, end = spacing.sheetPadding, top = spacing.s, bottom = spacing.sheetBottom),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .background(colors.content.copy(alpha = 0.18f), CircleShape),
            )
            content()
        }
    }
    if (backdrop != null) {
        GlassSurface(modifier = modifier, shape = SheetShape, backdrop = backdrop) { inner() }
    } else {
        Box(
            modifier
                .background(if (colors.isDark) colors.surfaceRaised else colors.surface, SheetShape)
                .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.glassBorder)), SheetShape),
        ) { inner() }
    }
}

/**
 * [EssageSheet] in a window of its own, over everything on the screen (the top bar and the
 * composer too). Stays up while it slides away after [visible] turns false.
 */
@Composable
fun EssageSheetDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = rememberEssageSheetState(visible)
    if (!state.onScreen) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        SideEffect {
            // The sheet draws its own scrim and motion; the window's dim and animation would double them.
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window?.setWindowAnimations(0)
        }
        // The back gesture goes to this window: the sheet listens on its dispatcher, not the screen's.
        val owner = remember(view) { view.findViewTreeOnBackPressedDispatcherOwner() }
        val sheet: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize()) { EssageSheet(state = state, onDismiss = onDismiss, content = content) }
        }
        if (owner != null) {
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides owner) { sheet() }
        } else {
            sheet()
        }
    }
}

private val SheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
