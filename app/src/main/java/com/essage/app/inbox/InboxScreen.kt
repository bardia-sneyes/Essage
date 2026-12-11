package com.essage.app.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import com.essage.app.essageApp
import androidx.compose.runtime.saveable.rememberSaveable
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.FloatingClearance
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedContainer
import com.essage.app.ui.SharedKeys
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageFab
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LargeTitle
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SnackbarTone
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How long a swiped-away thread can still be brought back. */
private const val UNDO_WINDOW_MILLIS = 5_000L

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
        )
    }
}

/**
 * Undo window of a pending delete, timed by the snackbar (which stretches it for screen
 * readers). Undone or expired decides it. If the screen goes away first (rotation), the view
 * model finishes the delete after the window instead of committing it on the spot.
 */
private suspend fun awaitDeleteUndo(
    viewModel: InboxViewModel,
    snackbar: EssageSnackbarHostState,
    res: android.content.res.Resources,
    threadId: Long,
    title: String,
) {
    val undone = try {
        snackbar.show(
            message = res.getString(R.string.inbox_snack_deleted, title),
            actionLabel = res.getString(R.string.inbox_undo),
            durationMillis = UNDO_WINDOW_MILLIS,
        )
    } catch (e: CancellationException) {
        viewModel.commitDeleteAfter(threadId, UNDO_WINDOW_MILLIS)
        throw e
    }
    if (undone) viewModel.undoDelete(threadId) else viewModel.commitDelete(threadId)
}

/** Delete, archive and unarchive, each with an undo snackbar. */
internal class ThreadActions(
    val delete: (InboxItem) -> Unit,
    val archive: (InboxItem) -> Unit,
    val unarchive: (InboxItem) -> Unit,
)

@Composable
internal fun rememberThreadActions(viewModel: InboxViewModel, snackbar: EssageSnackbarHostState): ThreadActions {
    val scope = rememberCoroutineScope()
    val res = LocalContext.current.resources
    // A rotation rebuilds the screen but not the view model: offer the undo again for deletes
    // that are still waiting.
    LaunchedEffect(viewModel, snackbar) {
        viewModel.reclaimPendingDeletes().forEach { (threadId, title) ->
            // Undispatched, so a cancel right after still reaches awaitDeleteUndo's handler.
            launch(start = CoroutineStart.UNDISPATCHED) { awaitDeleteUndo(viewModel, snackbar, res, threadId, title) }
        }
    }
    // A delete the store did not carry out: say so (the thread is back in the list).
    LaunchedEffect(viewModel, snackbar) {
        viewModel.deleteFailures.collect {
            snackbar.show(res.getString(R.string.inbox_snack_delete_failed), tone = SnackbarTone.Danger)
        }
    }
    return remember(viewModel, snackbar) {
        ThreadActions(
            // The undo window is timed by the snackbar (which stretches it for screen readers).
            // Leaving the screen cancels it; the view model then finishes the delete after the window.
            delete = { item ->
                viewModel.requestDelete(item)
                scope.launch(start = CoroutineStart.UNDISPATCHED) { awaitDeleteUndo(viewModel, snackbar, res, item.threadId, item.conversation.title) }
            },
            archive = { item ->
                viewModel.archive(item)
                scope.launch {
                    if (snackbar.show(res.getString(R.string.inbox_snack_archived, item.conversation.title), res.getString(R.string.inbox_undo), UNDO_WINDOW_MILLIS)) {
                        viewModel.undoArchive(item)
                    }
                }
            },
            unarchive = { item ->
                viewModel.unarchive(item)
                scope.launch {
                    if (snackbar.show(res.getString(R.string.inbox_snack_moved_to_inbox, item.conversation.title), res.getString(R.string.inbox_undo), UNDO_WINDOW_MILLIS)) {
                        viewModel.archive(item)
                    }
                }
            },
        )
    }
}

/**
 * Inbox gestures: swipe toward the end (right in LTR) archives, toward the start deletes with
 * undo. Pin and read/unread live in the long-press menu, next to archive and delete.
 */
@Composable
fun InboxScreen(
    /** [showHidden]: opened from the Spam section, so the texts the spam filters hide show at once. */
    onOpenConversation: (conversation: Conversation, showHidden: Boolean) -> Unit,
    onNewMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenArchived: () -> Unit,
) {
    val viewModel = inboxViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val actions = rememberThreadActions(viewModel, snackbar)
    var menuFor by remember { mutableStateOf<InboxItem?>(null) }
    var pendingDelete by remember { mutableStateOf<InboxItem?>(null) }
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
        onLongPress = { menuFor = it },
        onArchive = actions.archive,
        onDelete = actions.delete,
        onMarkAllRead = {
            val count = (state.pinned + state.items).count { it.conversation.unreadCount > 0 } +
                state.archived.count { it.conversation.unreadCount > 0 }
            viewModel.markAllRead()
            scope.launch {
                snackbar.show(res.getQuantityString(R.plurals.inbox_marked_read, count, count))
            }
        },
    )


    menuFor?.let { item ->
        ThreadActionsDialog(
            item = item,
            archived = false,
            onDismiss = { menuFor = null },
            onTogglePin = {
                menuFor = null
                viewModel.togglePin(item)
            },
            onToggleRead = {
                menuFor = null
                viewModel.toggleRead(item)
            },
            onToggleArchive = {
                menuFor = null
                actions.archive(item)
            },
            onDelete = {
                menuFor = null
                pendingDelete = item
            },
            onSpam = if (item.conversation.isGroup) null else ({
                menuFor = null
                if (item.isSpam) viewModel.markNotSpam(item) else viewModel.reportSpam(item)
                scope.launch {
                    snackbar.show(res.getString(if (item.isSpam) R.string.inbox_snack_not_spam else R.string.inbox_snack_moved_to_spam, item.conversation.title))
                }
            }),
        )
    }

    pendingDelete?.let { item ->
        DeleteThreadDialog(
            item = item,
            onConfirm = {
                pendingDelete = null
                actions.delete(item)
            },
            onDismiss = { pendingDelete = null },
        )
    }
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
    /** The top bar's "Mark all read", offered while anything is unread. */
    onMarkAllRead: () -> Unit = {},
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
    val fabExpanded by remember { derivedStateOf { listState.firstVisibleItemIndex < 3 } }
    // Across the whole inbox, not just the chip in effect.
    val unread = state.unreadThreads
    val filter = state.filter
    val filters = state.filters
    val pinned = state.pinned
    val rows = state.items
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
                    modifier = Modifier.fillMaxSize(),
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
                            modifier = Modifier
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
                    )
                    if (showArchiveEntry) {
                        item(key = "archived-entry", contentType = "archived") {
                            ArchivedEntry(
                                count = state.archived.size,
                                unread = state.archived.sumOf { it.conversation.unreadCount },
                                onClick = onOpenArchived,
                                modifier = Modifier.essageItem(this, reduced),
                            )
                        }
                    }
                }
            }
        }

        GlassTopBar(
            title = title,
            collapse = { if (state.loading) 0f else collapse },
            backdrop = backdrop,
            actions = {
                AnimatedVisibility(
                    visible = unread > 0 && !state.loading,
                    enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
                        scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.6f),
                    exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
                        scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.6f),
                ) {
                    GlyphButton(type = GlyphType.Read, label = stringResource(R.string.inbox_mark_all_read), onClick = onMarkAllRead)
                }
                GlyphButton(type = GlyphType.Settings, label = stringResource(R.string.inbox_settings), onClick = onOpenSettings)
            },
        )

        Column(
            Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(spacing.gutter),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            EssageSnackbarHost(state = snackbar)
            if (state.pinned.isNotEmpty() || state.items.isNotEmpty() || state.loading) {
                // Grows into the New message screen, and that screen shrinks back into it.
                SharedContainer(SharedKeys.NEW_MESSAGE, small = true) { container ->
                    EssageFab(
                        text = stringResource(R.string.inbox_new_message),
                        glyph = GlyphType.Compose,
                        expanded = fabExpanded,
                        onClick = onNewMessage,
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
private fun SearchPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val searchLabel = stringResource(R.string.inbox_search)
    SharedBounds(SharedKeys.SEARCH) { shared ->
        Row(
            modifier
                .then(shared)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .glass(EssageTheme.shapes.pill, colors)
                .clip(EssageTheme.shapes.pill)
                .clickable(role = Role.Button, onClickLabel = searchLabel) { onClick() }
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
private fun ArchivedEntry(count: Int, unread: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Row(
        modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .clip(EssageTheme.shapes.l)
            .clickable(onClick = onClick)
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
internal fun DeleteThreadDialog(item: InboxItem, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = stringResource(R.string.inbox_delete_thread_title),
        message = stringResource(R.string.inbox_delete_thread_message, item.conversation.title),
        confirmLabel = stringResource(R.string.inbox_delete),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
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
