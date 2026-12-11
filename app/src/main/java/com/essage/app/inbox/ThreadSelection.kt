package com.essage.app.inbox

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Threads picked in a list, by id. Selecting is a mode of its own ([active]): it can be on with
 * nothing picked, so switching to another filter to pick there doesn't end it. Pure and immutable.
 */
@Immutable
data class ThreadSelection(
    val active: Boolean = false,
    val ids: Set<Long> = emptySet(),
    /** The thread it began with: the checks spread out from its row. */
    val origin: Long? = null,
) {
    val count: Int get() = ids.size

    operator fun contains(threadId: Long): Boolean = threadId in ids

    /** A tap adds or removes [threadId]; removing the last one ends it. */
    fun toggle(threadId: Long): ThreadSelection = when {
        threadId !in ids -> copy(ids = ids + threadId)
        ids.size == 1 -> None
        else -> copy(ids = ids - threadId)
    }

    /** Picks all of [shown], or when they all are picked already, none of them. */
    fun toggleAll(shown: Collection<Long>): ThreadSelection =
        copy(ids = if (ids.containsAll(shown)) ids - shown.toSet() else ids + shown)

    /** A drag from one row to another: every row of [order] between the two joins ([add]) or leaves. */
    fun dragged(order: List<Long>, from: Long, to: Long, add: Boolean): ThreadSelection {
        val a = order.indexOf(from)
        val b = order.indexOf(to)
        if (a < 0 || b < 0) return this
        val span = order.subList(minOf(a, b), maxOf(a, b) + 1).toSet()
        return copy(ids = if (add) ids + span else ids - span)
    }

    /** Only what is on the list: nothing out of sight is ever acted on. */
    fun retain(shown: Collection<Long>): ThreadSelection {
        val present = shown.toHashSet()
        return if (present.containsAll(ids)) this else copy(ids = ids.filterTo(LinkedHashSet()) { it in present })
    }

    companion object {
        val None = ThreadSelection()

        fun startWith(threadId: Long) = ThreadSelection(active = true, ids = setOf(threadId), origin = threadId)

        /** Keeps a selection across a rotation. */
        val Saver: Saver<ThreadSelection, Any> = Saver(
            save = { if (it.active) it.ids.toLongArray() else null },
            restore = { ThreadSelection(active = true, ids = (it as LongArray).toSet()) },
        )
    }
}

/** What a list's rows need to know while threads are picked from it. */
@Immutable
internal class RowSelection(
    val selection: ThreadSelection,
    /** The thread whose menu is open: its row stays lit. */
    val held: Long?,
    private val places: Map<Long, Int>,
    val onToggle: (InboxItem) -> Unit,
) {
    /** How many rows away from where the selection began: its check comes in that many steps later. */
    fun distance(threadId: Long): Int {
        val origin = places[selection.origin ?: return 0] ?: return 0
        return abs((places[threadId] ?: return 0) - origin)
    }
}

/** [RowSelection] for rows shown in [order]. */
@Composable
internal fun rememberRowSelection(
    selection: ThreadSelection,
    order: List<Long>,
    held: Long?,
    onSelectionChange: (ThreadSelection) -> Unit,
): RowSelection {
    val haptics = rememberEssageHaptics()
    val current by rememberUpdatedState(selection)
    val change by rememberUpdatedState(onSelectionChange)
    val places = remember(order) { order.withIndex().associate { (index, id) -> id to index } }
    return remember(selection, held, places) {
        RowSelection(selection, held, places) { item ->
            haptics.tick()
            change(current.toggle(item.threadId))
        }
    }
}

/**
 * While selecting, a finger drawn down (or up) over the checks picks every row it passes, and back
 * over them lets go of them again. Near the top or bottom edge the list scrolls along, faster the
 * closer to it. A tap, or a drag that starts beside the checks, is left to the rows and the list.
 */
@Composable
internal fun Modifier.dragToSelect(
    listState: LazyListState,
    selection: ThreadSelection,
    order: List<Long>,
    onSelectionChange: (ThreadSelection) -> Unit,
): Modifier {
    val haptics = rememberEssageHaptics()
    val current by rememberUpdatedState(selection)
    val rows by rememberUpdatedState(order)
    val change by rememberUpdatedState(onSelectionChange)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    if (!selection.active) return this
    return pointerInput(listState, rtl) {
        val zone = CheckZone.toPx()
        val edge = 120.dp.toPx()
        val fastest = 16.dp.toPx()

        fun threadAt(y: Float): Long? {
            val info = listState.layoutInfo
            val at = y + info.viewportStartOffset
            return info.visibleItemsInfo.firstOrNull { at >= it.offset && at < it.offset + it.size }?.key as? Long
        }

        coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val inset = if (rtl) size.width - down.position.x else down.position.x
                val from = threadAt(down.position.y)
                if (inset > zone || from == null) return@awaitEachGesture
                val before = current
                val add = from !in before
                var y = down.position.y
                var reached: Long? = null
                fun reach() {
                    val to = threadAt(y) ?: return
                    if (to == reached) return
                    reached = to
                    haptics.tick()
                    change(before.dragged(rows, from, to, add))
                }

                var scrolling: Job? = null
                try {
                    while (true) {
                        // Ahead of the rows and the list, which would take it for a tap or a scroll.
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val finger = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (finger.changedToUpIgnoreConsumed()) {
                            if (scrolling != null) finger.consume()
                            break
                        }
                        y = finger.position.y
                        if (scrolling == null) {
                            if (abs(y - down.position.y) <= viewConfiguration.touchSlop) continue
                            scrolling = launch {
                                while (isActive) {
                                    withFrameNanos { }
                                    val pull = when {
                                        y < edge -> (y - edge) / edge
                                        y > size.height - edge -> (y - (size.height - edge)) / edge
                                        else -> 0f
                                    }.coerceIn(-1f, 1f)
                                    if (pull != 0f && listState.scrollBy(pull * abs(pull) * fastest) != 0f) reach()
                                }
                            }
                        }
                        finger.consume()
                        reach()
                    }
                } finally {
                    scrolling?.cancel()
                }
            }
        }
    }
}

/** From the screen's edge to just past the checks. */
private val CheckZone = 60.dp

/**
 * The bar while threads are selected: done, how many, and all or none of those on the list. Goes in a
 * [com.essage.app.ui.BarSwap], which draws it as it last was while it leaves.
 */
@Composable
internal fun ThreadSelectionBar(
    count: Int,
    allSelected: Boolean,
    /** The list's large title scrolling away (see [GlassTopBar]): the bar frosts as it goes. */
    collapse: () -> Float,
    backdrop: Backdrop?,
    onClose: () -> Unit,
    onToggleAll: () -> Unit,
) {
    GlassTopBar(
        title = pluralStringResource(R.plurals.inbox_selected, count, count),
        collapse = { 1f },
        frost = collapse,
        backdrop = backdrop,
        navigation = { GlyphButton(type = GlyphType.Close, label = stringResource(R.string.inbox_selection_done), onClick = onClose) },
        actions = {
            GlyphButton(
                type = GlyphType.SelectAll,
                label = stringResource(if (allSelected) R.string.inbox_deselect_all else R.string.inbox_select_all),
                onClick = onToggleAll,
                // Filled once everything is: the same button lets go of it all.
                accent = allSelected,
            )
        },
    )
}
