package com.essage.app.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.money.MoneyGlyph
import com.essage.app.money.MoneyIcon
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/** The two sides of the first screen. */
enum class HomeTab { Messages, Financials }

/**
 * The app's first screen: the inbox, and beside it the user's money, one tap apart on a dock that
 * floats over both. Each keeps its place while the other shows. Without [financials] (turned off, or
 * no bank has texted) there is no dock, and this is only the inbox.
 */
@Composable
internal fun HomeScreen(
    tab: HomeTab,
    onTab: (HomeTab) -> Unit,
    financials: Boolean,
    /** Payments waiting for a label. */
    toLabel: Int,
    messages: @Composable (docked: Boolean, onSelecting: (Boolean) -> Unit) -> Unit,
    money: @Composable () -> Unit,
) {
    val reduced = EssageTheme.reducedMotion
    val shown = if (financials) tab else HomeTab.Messages
    val kept = rememberSaveableStateHolder()
    // Selecting threads needs the room: "Bulk actions" takes the dock's place.
    var selecting by remember { mutableStateOf(false) }
    BackHandler(enabled = shown == HomeTab.Financials) { onTab(HomeTab.Messages) }
    Box(Modifier.fillMaxSize().background(EssageTheme.colors.background)) {
        AnimatedContent(
            targetState = shown,
            transitionSpec = {
                fadeIn(EssageMotion.crossfade<Float>().orSnap(reduced)) togetherWith fadeOut(EssageMotion.crossfade<Float>().orSnap(reduced)) using null
            },
            label = "homeTab",
        ) { side ->
            kept.SaveableStateProvider(side.name) {
                when (side) {
                    HomeTab.Messages -> messages(financials) { selecting = it }
                    HomeTab.Financials -> money()
                }
            }
        }
        AnimatedVisibility(
            visible = financials && !(selecting && shown == HomeTab.Messages),
            enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) + slideInVertically(EssageMotion.standard<IntOffset>().orSnap(reduced)) { it / 2 },
            exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) + slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            // The inbox's round New message button stands at the end of it.
            val room by animateDpAsState(
                if (shown == HomeTab.Messages) DockHeight + EssageTheme.spacing.s else 0.dp,
                EssageMotion.standard<Dp>().orSnap(reduced),
                label = "dockRoom",
            )
            HomeDock(
                shown,
                onTab,
                toLabel,
                Modifier.navigationBarsPadding().padding(EssageTheme.spacing.gutter).padding(end = room.coerceAtLeast(0.dp)),
            )
        }
    }
}

/** As tall as the New message button beside it. */
private val DockHeight = 56.dp

@Composable
internal fun HomeDock(tab: HomeTab, onTab: (HomeTab) -> Unit, toLabel: Int, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.pill
    val reduced = EssageTheme.reducedMotion
    val at by animateFloatAsState(if (tab == HomeTab.Messages) 0f else 1f, EssageMotion.standard<Float>().orSnap(reduced), label = "dockTab")
    val fill = colors.content
    Row(
        modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(DockHeight)
            .shadow(14.dp, shape, ambientColor = colors.shadow.copy(alpha = 0.3f), spotColor = colors.shadow.copy(alpha = 0.3f))
            .background(if (colors.isDark) colors.surfaceRaised else colors.surface, shape)
            .glass(shape, colors)
            .clip(shape)
            .padding(5.dp)
            // One fill that slides from tab to tab.
            .drawBehind {
                val half = size.width / 2
                val start = at * half
                val left = if (layoutDirection == LayoutDirection.Rtl) half - start else start
                drawRoundRect(fill, Offset(left, 0f), Size(half, size.height), CornerRadius(size.height / 2))
            }
            .selectableGroup(),
    ) {
        DockTab(stringResource(R.string.inbox_title), MoneyIcon.Chat, tab == HomeTab.Messages, 0) { onTab(HomeTab.Messages) }
        DockTab(stringResource(R.string.money_title), MoneyIcon.Chart, tab == HomeTab.Financials, toLabel) { onTab(HomeTab.Financials) }
    }
}

@Composable
private fun RowScope.DockTab(label: String, icon: MoneyIcon, selected: Boolean, count: Int, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    val ink by animateColorAsState(
        if (selected) colors.background else colors.contentMuted,
        EssageMotion.snappy<androidx.compose.ui.graphics.Color>().orSnap(EssageTheme.reducedMotion),
        label = "dockInk",
    )
    val waiting = if (count > 0) stringResource(R.string.home_to_label, localDigits(count)) else null
    Row(
        Modifier
            .weight(1f)
            .fillMaxHeight()
            .selectable(selected, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab) {
                if (!selected) haptics.tick()
                onClick()
            }
            .semantics(mergeDescendants = true) { if (waiting != null) contentDescription = "$label, $waiting" }
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Large text needs the room.
        if (LocalDensity.current.fontScale <= 1.2f) MoneyGlyph(icon, size = 19.dp, color = ink)
        Text(
            label,
            style = type.label.copy(fontFamily = type.fonts.semiBold),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (count > 0) {
            Text(
                localDigits(if (count > 99) "99+" else count.toString()),
                style = type.caption.copy(fontFamily = type.fonts.semiBold),
                color = if (selected) colors.content else colors.background,
                maxLines = 1,
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .background(if (selected) colors.background else colors.content, EssageTheme.shapes.pill)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}
