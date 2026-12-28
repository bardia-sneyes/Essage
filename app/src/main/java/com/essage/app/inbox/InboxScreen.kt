package com.essage.app.inbox

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.R
import com.essage.app.discounts.codes
import com.essage.app.essageApp
import androidx.compose.runtime.saveable.rememberSaveable
import com.essage.app.ui.BarSwap
import com.essage.app.ui.FloatingClearance
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedContainer
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.glideToStart
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageFab
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LargeTitle
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.telephony.Conversation
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** One inbox view model per screen; the archive gets its own instance of the same class. */
@Composable
internal fun inboxViewModel(): InboxViewModel {
    val app = LocalContext.current.essageApp
    return viewModel {
        InboxViewModel(
            source = app.inbox,
            repository = app.telephony.repository,
            prefs = app.data.conversations,
            spam = app.data.spam,
            commitScope = app.appScope,
            onThreadDeleted = app.notifier::onThreadDeleted,
            onAllRead = app.notifier::cancelAllThreads,
            onThreadRead = app.notifier::cancelThread,
            drafts = app.data.drafts,
            blocking = app.data.blocking,
        )
    }
}

/**
 * Inbox gestures: swipe toward the end (right in LTR) archives, toward the start deletes with undo.
 * A held row opens its menu with everything else, where "Select" starts picking several; the New
 * message button then turns into "Bulk actions", which opens the same menu for all of them.
 */
@Composable
fun InboxScreen(
    /** [showHidden]: opened from the Spam section, so the texts the spam filters hide show at once. */
    onOpenConversation: (conversation: Conversation, showHidden: Boolean) -> Unit,
    onNewMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenArchived: () -> Unit,
    onOpenDiscounts: () -> Unit,
    onOpenMoney: () -> Unit,
) {
    val viewModel = inboxViewModel()
    val discounts by rememberDiscountCount()
    val money by rememberMoneyAvailable()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val actions = rememberThreadActions(viewModel, snackbar)
    var menu by remember { mutableStateOf<ThreadMenuTarget?>(null) }
    var selection by rememberSaveable(stateSaver = ThreadSelection.Saver) { mutableStateOf(ThreadSelection.None) }
    val scope = rememberCoroutineScope()
    val res = LocalContext.current.resources
    InboxContent(
        state = state,
        snackbar = snackbar,
        onOpenConversation = onOpenConversation,
        onNewMessage = onNewMessage,
        onOpenSettings = onOpenSettings,
        onOpenSearch = onOpenSearch,
        onOpenArchived = onOpenArchived,
        onSelectFilter = viewModel::setFilter,
        onLongPress = { menu = ThreadMenuTarget(listOf(it), bulk = false) },
        onArchive = { actions.archive(listOf(it)) },
        onDelete = { actions.delete(listOf(it)) },
        onMarkAllRead = {
            val count = (state.pinned + state.items).count { it.conversation.unreadCount > 0 } +
                state.archived.count { it.conversation.unreadCount > 0 }
            viewModel.markAllRead()
            scope.launch {
                snackbar.show(res.getQuantityString(R.plurals.inbox_marked_read, count, count))
            }
        },
        selection = selection,
        onSelectionChange = { selection = it },
        held = menu?.heldThread,
        onBulkActions = { menu = ThreadMenuTarget(it, bulk = true) },
        discounts = discounts,
        onOpenDiscounts = onOpenDiscounts,
        money = money,
        onOpenMoney = onOpenMoney,
    )
    ThreadMenuSheet(
        target = menu,
        archived = false,
        actions = actions,
        onDismiss = { menu = null },
        onSelect = { selection = ThreadSelection.startWith(it.threadId) },
        onActed = { selection = ThreadSelection.None },
    )
}

/** How many discount codes may still work. Looks again as texts come and go, not as they are read. */
@Composable
private fun rememberDiscountCount(): State<Int> {
    val app = LocalContext.current.essageApp
    val flow = remember(app) {
        val texts = app.inbox.lists.filterNotNull().map { lists ->
            (lists.pinned + lists.inbox + lists.archived).map { it.threadId to it.conversation.dateMillis }
        }.distinctUntilChanged()
        app.discounts.count(texts).catch { e -> Log.w("Discounts", "Could not look for discount codes", e) }
    }
    return flow.collectAsStateWithLifecycle(initialValue = app.discounts.latest?.codes() ?: 0)
}

/** Whether the bar leads to the Money screen: it is on, and there are bank texts to fill it. */
@Composable
private fun rememberMoneyAvailable(): State<Boolean> {
    val app = LocalContext.current.essageApp
    val flow = remember(app) {
        app.money.available(app.inbox.lists.filterNotNull().map { lists -> (lists.pinned + lists.inbox + lists.archived).map { it.conversation } })
    }
    return flow.collectAsStateWithLifecycle(initialValue = false)
}

/** The inbox as drawn from [state]; long-press menus and undo live in [InboxScreen]. */
@Composable
internal fun InboxContent(
    state: InboxUiState,
    snackbar: EssageSnackbarHostState,
    /** [showHidden]: opened from the Spam section, so the texts the spam filters hide show at once. */
    onOpenConversation: (conversation: Conversation, showHidden: Boolean) -> Unit,
    onNewMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenArchived: () -> Unit,
    onSelectFilter: (InboxFilter) -> Unit,
    onLongPress: (InboxItem) -> Unit,
    onArchive: (InboxItem) -> Unit,
    onDelete: (InboxItem) -> Unit,
    /** The top bar's "Mark all read", offered while anything is unread; it has asked already. */
    onMarkAllRead: () -> Unit = {},
    selection: ThreadSelection = ThreadSelection.None,
    onSelectionChange: (ThreadSelection) -> Unit = {},
    /** The thread whose menu is open. */
    held: Long? = null,
    /** The New message button while selecting: the selected threads, in list order. */
    onBulkActions: (List<InboxItem>) -> Unit = {},
    /** How many discount codes may still work; the bar leads to them while there are any. */
    discounts: Int = 0,
    onOpenDiscounts: () -> Unit = {},
    /** The bar leads to the Money screen. */
    money: Boolean = false,
    onOpenMoney: () -> Unit = {},
) {
    val reduced = EssageTheme.reducedMotion
    val spacing = EssageTheme.spacing
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val backdrop = rememberBackdrop()
    // 0 with the large title in full view, 1 once it has scrolled under the bar.
    val collapseDistance = with(density) { 64.dp.toPx() }
    val collapse by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / collapseDistance).coerceIn(0f, 1f)
        }
    }
    // The search pill (the second item) is wholly under the bar, which then offers search itself.
    val searchInBar by remember { derivedStateOf { listState.firstVisibleItemIndex > 1 } }
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex < 3 } }
    // Across the whole inbox, not just the chip in effect.
    val unread = state.unreadThreads
    val filter = state.filter
    val filters = state.filters
    val pinned = state.pinned
    val rows = state.items
    val selecting = selection.active
    val order = remember(pinned, rows) { pinned.map { it.threadId } + rows.map { it.threadId } }
    val rowSelection = rememberRowSelection(selection, order, held, onSelectionChange)
    // A thread that left the list (archived elsewhere, filtered out) is no longer selected.
    if (selecting && !state.loading) LaunchedEffect(order) { onSelectionChange(selection.retain(order)) }
    BackHandler(enabled = selecting) { onSelectionChange(ThreadSelection.None) }
    // What doesn't belong to selecting steps back meanwhile.
    val quiet by animateFloatAsState(if (selecting) 0.35f else 1f, EssageMotion.standard<Float>().orSnap(reduced), label = "quiet")
    // Threads present on the first load glide in one after another; anything later just appears.
    // Only once per process: coming back to the inbox shows it as it was, with nothing to wait for.
    val intro = remember { !InboxIntro.played }
    val introKeys = remember(state.loading) {
        if (state.loading || !intro) emptyMap() else (state.pinned + state.items).take(EssageMotion.STAGGER_LIMIT).mapIndexed { i, it -> it.threadId to i }.toMap()
    }
    LaunchedEffect(state.loading) { if (!state.loading) InboxIntro.played = true }
    val played = remember { HashSet<Long>().apply { if (!intro) addAll(listOf(TITLE_KEY, SEARCH_KEY, FILTERS_KEY)) } }
    val entranceIndex: (InboxItem, Int) -> Int? = { item, _ ->
        introKeys[item.threadId]?.takeIf { played.add(item.threadId) }?.plus(HEADER_STAGGER)
    }
    val statusBars = WindowInsets.statusBars.asPaddingValues()
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    val topInset = statusBars.calculateTopPadding() + 60.dp
    // Only the row being opened carries shared elements; it gets them one frame before leaving.
    var opening by rememberSaveable { mutableStateOf<Long?>(null) }
    val openScope = rememberCoroutineScope()
    val pendingOpen = remember { arrayOfNulls<Job>(1) }
    val openRow: (InboxItem) -> Unit = open@{ item ->
        // A second tap while the first is on its way opens nothing more.
        if (pendingOpen[0]?.isActive == true) return@open
        val ready = opening == item.threadId
        opening = item.threadId
        val showHidden = filter == InboxFilter.Spam
        pendingOpen[0] = openScope.launch {
            if (!ready) {
                withFrameNanos { }
                withFrameNanos { }
            }
            onOpenConversation(item.conversation, showHidden)
        }
    }
    val sharedRow: (InboxItem) -> Boolean = { it.threadId == opening }
    val title = stringResource(R.string.inbox_title)
    val archiveLabel = stringResource(R.string.inbox_archive)
    val deleteLabel = stringResource(R.string.inbox_delete)
    val pinnedLabel = stringResource(R.string.inbox_label_pinned)
    val recentLabel = stringResource(R.string.inbox_label_recent)

    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .backdropSource(backdrop),
        ) {
            AuroraBackground(
                Modifier
                    .fillMaxWidth()
                    .height(460.dp)
                    .graphicsLayer {
                        // The glow drifts up a little slower than the list: a soft parallax.
                        translationY = -collapse * 60.dp.toPx()
                    },
            )
            if (state.loading) {
                // The title is already on screen here: it must not fade in again once the list arrives.
                remember { played.add(TITLE_KEY) }
                Column(Modifier.padding(top = topInset)) {
                    LargeTitle(title = title, collapse = { 0f })
                    Spacer(Modifier.height(spacing.l))
                    SkeletonRows()
                }
            } else {
                val showArchiveEntry = filter == InboxFilter.All && state.archived.isNotEmpty()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .dragToSelect(listState, selection, order, onSelectionChange),
                    contentPadding = PaddingValues(
                        top = topInset,
                        bottom = navBars.calculateBottomPadding() + FloatingClearance,
                    ),
                ) {
                    item(key = "title", contentType = "title") {
                        val appear = rememberEntrance("title", 0, play = played.add(TITLE_KEY))
                        LargeTitle(
                            title = title,
                            subtitle = when (unread) {
                                0 -> stringResource(R.string.inbox_all_caught_up)
                                else -> pluralStringResource(R.plurals.inbox_unread_conversations, unread, unread)
                            },
                            collapse = { collapse },
                            modifier = Modifier.entrance({ appear.value }),
                        )
                    }
                    item(key = "search", contentType = "search") {
                        val appear = rememberEntrance("search", 1, play = played.add(SEARCH_KEY))
                        SearchPill(
                            onClick = onOpenSearch,
                            shared = !searchInBar,
                            enabled = !selecting,
                            modifier = Modifier
                                .graphicsLayer { alpha = quiet }
                                .entrance({ appear.value })
                                .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.l),
                        )
                    }
                    if (filters.size > 1) {
                        item(key = "filters", contentType = "filters") {
                            val appear = rememberEntrance("filters", 2, play = played.add(FILTERS_KEY))
                            FilterRow(
                                filters = filters,
                                selected = filter,
                                onSelect = onSelectFilter,
                                modifier = Modifier.entrance({ appear.value }),
                            )
                        }
                    }
                    val rowStart: (InboxItem) -> SwipeAction = { item ->
                        SwipeAction(
                            label = archiveLabel,
                            glyph = GlyphType.Archive,
                            tone = SwipeTone.Accent,
                            dismisses = true,
                            onSwipe = { onArchive(item) },
                        )
                    }
                    val rowEnd: (InboxItem) -> SwipeAction = { item ->
                        SwipeAction(
                            label = deleteLabel,
                            glyph = GlyphType.Trash,
                            tone = SwipeTone.Danger,
                            dismisses = true,
                            onSwipe = { onDelete(item) },
                        )
                    }
                    if (pinned.isNotEmpty()) {
                        listLabel("label-pinned", pinnedLabel, GlyphType.Pin)
                        threadRows(
                            items = pinned,
                            now = state.now,
                            reduced = reduced,
                            onOpen = openRow,
                            onLongPress = onLongPress,
                            startAction = rowStart,
                            endAction = rowEnd,
                            grouped = true,
                            entranceIndex = entranceIndex,
                            shared = sharedRow,
                            spamTag = filter != InboxFilter.Spam,
                            selection = rowSelection,
                        )
                        if (rows.isNotEmpty()) listLabel("label-inbox", recentLabel)
                    } else if (rows.isNotEmpty()) {
                        item(key = "label-gap", contentType = "gap") { Spacer(Modifier.height(spacing.s)) }
                    }
                    if (pinned.isEmpty() && rows.isEmpty()) {
                        item(key = "empty", contentType = "empty") {
                            EmptyState(
                                title = when (filter) {
                                    InboxFilter.All -> stringResource(R.string.inbox_empty_all)
                                    InboxFilter.Unread -> stringResource(R.string.inbox_all_caught_up)
                                    else -> stringResource(R.string.inbox_empty_filter, stringResource(filter.label).lowercase())
                                },
                                detail = stringResource(if (filter == InboxFilter.Unread) R.string.inbox_empty_unread_detail else R.string.inbox_empty_detail),
                                glyph = if (filter == InboxFilter.Unread) GlyphType.Check else GlyphType.Compose,
                                action = if (filter == InboxFilter.All) {
                                    {
                                        EssageButton(
                                            text = stringResource(R.string.inbox_new_message),
                                            onClick = onNewMessage,
                                            style = EssageButtonStyle.Accent,
                                            leading = { Glyph(GlyphType.Plus, size = 20.dp) },
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.padding(top = spacing.xl),
                            )
                        }
                    }
                    threadRows(
                        items = rows,
                        now = state.now,
                        reduced = reduced,
                        onOpen = openRow,
                        onLongPress = onLongPress,
                        startAction = rowStart,
                        endAction = rowEnd,
                        entranceIndex = entranceIndex,
                        shared = sharedRow,
                        spamTag = filter != InboxFilter.Spam,
                        selection = rowSelection,
                    )
                    if (showArchiveEntry) {
                        item(key = "archived-entry", contentType = "archived") {
                            ArchivedEntry(
                                count = state.archived.size,
                                unread = state.archived.sumOf { it.conversation.unreadCount },
                                onClick = onOpenArchived,
                                enabled = !selecting,
                                modifier = Modifier.essageItem(this, reduced).graphicsLayer { alpha = quiet },
                            )
                        }
                    }
                }
            }
        }

        BarSwap(
            replacement = if (selecting) {
                {
                    ThreadSelectionBar(
                        count = selection.count,
                        allSelected = order.isNotEmpty() && selection.ids.containsAll(order),
                        collapse = { collapse },
                        backdrop = backdrop,
                        onClose = { onSelectionChange(ThreadSelection.None) },
                        onToggleAll = { onSelectionChange(selection.toggleAll(order)) },
                    )
                }
            } else {
                null
            },
        ) {
            InboxTopBar(
                // Further down the filter chips are out of sight: the bar says which one is in effect.
                title = if (filter == InboxFilter.All) title else stringResource(filter.label),
                collapse = { if (state.loading) 0f else collapse },
                backdrop = backdrop,
                searchShown = searchInBar && !state.loading,
                markAllShown = unread > 0 && !state.loading,
                onTitleClick = { openScope.launch { listState.glideToStart(reduced) } },
                onOpenSearch = onOpenSearch,
                onMarkAllRead = onMarkAllRead,
                onOpenSettings = onOpenSettings,
                discounts = if (state.loading) 0 else discounts,
                onOpenDiscounts = onOpenDiscounts,
                money = money && !state.loading,
                onOpenMoney = onOpenMoney,
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(spacing.gutter),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            EssageSnackbarHost(state = snackbar)
            if (state.pinned.isNotEmpty() || state.items.isNotEmpty() || state.loading || selecting) {
                // Grows into the New message screen, and that screen shrinks back into it.
                SharedContainer(SharedKeys.NEW_MESSAGE, small = true) { container ->
                    // One button all along, so it turns from one into the other in place.
                    EssageFab(
                        text = stringResource(if (selecting) R.string.inbox_bulk_actions else R.string.inbox_new_message),
                        glyph = if (selecting) GlyphType.Checklist else GlyphType.Compose,
                        expanded = selecting || fabExpanded,
                        enabled = !selecting || selection.count > 0,
                        nudge = selection.count,
                        onClick = { if (selecting) onBulkActions((pinned + rows).filter { it.threadId in selection }) else onNewMessage() },
                        modifier = container,
                    )
                }
            }
        }
    }
}

/** Whether the inbox's first-load entrance has played in this process. */
internal object InboxIntro {
    @Volatile var played = false
}

private const val TITLE_KEY = -1L
private const val SEARCH_KEY = -2L
private const val FILTERS_KEY = -3L

/** Rows wait for the title, the search pill and the chips before coming in. */
private const val HEADER_STAGGER = 3

/** Looks like a search field; tapping it opens search, where it becomes the real field. */
@Composable
private fun SearchPill(
    onClick: () -> Unit,
    /** False while the bar's search button stands in for it: only one of them opens into the field. */
    shared: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val searchLabel = stringResource(R.string.inbox_search)
    SharedBounds(SharedKeys.SEARCH, enabled = shared, remeasure = true) { bounds ->
        Row(
            modifier
                .then(bounds)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .glass(EssageTheme.shapes.pill, colors)
                .clip(EssageTheme.shapes.pill)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = searchLabel) { onClick() }
                .padding(horizontal = spacing.l),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s + spacing.xxs),
        ) {
            Glyph(GlyphType.Search, size = 20.dp, color = colors.contentMuted)
            Text(stringResource(R.string.inbox_search_messages), style = EssageTheme.typography.body, color = colors.contentMuted)
        }
    }
}

@Composable
private fun ArchivedEntry(count: Int, unread: Int, onClick: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Row(
        modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .clip(EssageTheme.shapes.l)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = spacing.textInset - spacing.gutter, vertical = spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m + spacing.xxs),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .glass(CircleShape, colors),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(GlyphType.Archive, size = 22.dp, color = colors.contentMuted)
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.inbox_archived_title), style = EssageTheme.typography.bodyStrong)
            Text(
                text = pluralStringResource(R.plurals.inbox_archived_count, count, count),
                style = EssageTheme.typography.caption.copy(fontSize = EssageTheme.typography.label.fontSize),
                color = colors.contentMuted,
            )
        }
        if (unread > 0) Counter(unread, accent = false)
        Glyph(GlyphType.Back, size = 18.dp, color = colors.contentMuted, modifier = Modifier.graphicsLayer { rotationZ = 180f })
    }
}

@Composable
private fun FilterRow(
    filters: List<InboxFilter>,
    selected: InboxFilter,
    onSelect: (InboxFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val fill = EssageTheme.colors.content
    // One fill slides and stretches from the old filter to the new. The row draws it (seen in the
    // gaps between tags) and each tag draws the part over itself above its glass, its text turning
    // as the fill covers it. Where each tag's touch target sits (x, width) in the row, and its
    // pill's size: the pill is centered in the target, which can be wider.
    val targets = remember { mutableStateMapOf<InboxFilter, Pair<Float, Float>>() }
    val pills = remember { mutableStateMapOf<InboxFilter, IntSize>() }
    // A filter's pill (x, width) in the row.
    fun bounds(filter: InboxFilter): Pair<Float, Float>? {
        val (x, w) = targets[filter] ?: return null
        val pill = pills[filter] ?: return null
        return x + (w - pill.width) / 2 to pill.width.toFloat()
    }
    val left = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    val target = bounds(selected)
    LaunchedEffect(selected, target) {
        val (x, w) = target ?: return@LaunchedEffect
        if (!placed || reduced) {
            left.snapTo(x)
            width.snapTo(w)
            placed = true
        } else {
            launch { left.animateTo(x, EssageMotion.standard()) }
            launch { width.animateTo(w, EssageMotion.standard()) }
        }
    }
    // The fill's span over one tag, in that tag's pixels; the whole tag for the chosen one until
    // the row is laid out.
    fun span(filter: InboxFilter): ClosedFloatingPointRange<Float>? {
        val x = bounds(filter)?.first
        if (!placed || x == null) return if (filter == selected) 0f..WHOLE_TAG else null
        val from = left.value - x
        return from..from + width.value
    }
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = spacing.gutter, vertical = spacing.m)
            .drawBehind {
                // At the pills' height, centered like them.
                val pill = pills[selected]?.height?.toFloat()
                if (placed && pill != null) {
                    drawRoundRect(
                        fill,
                        topLeft = Offset(left.value, (size.height - pill) / 2),
                        size = Size(width.value, pill),
                        cornerRadius = CornerRadius(pill / 2),
                    )
                }
            },
        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
    ) {
        filters.forEach { filter ->
            Tag(
                text = stringResource(filter.label),
                selected = filter == selected,
                onClick = { onSelect(filter) },
                modifier = Modifier.onPlaced { targets[filter] = it.positionInParent().x to it.size.width.toFloat() },
                onPillSized = { pills[filter] = it },
                selectionSpan = { span(filter) },
            )
        }
    }
}

/** A span past any tag's width: the whole tag. */
private const val WHOLE_TAG = 100_000f
