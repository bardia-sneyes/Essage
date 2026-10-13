package com.essage.app.inbox

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.agents.AgentInboxRow
import com.essage.app.agents.AgentRowDialog
import com.essage.core.agents.AgentThread
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.Dispatchers
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.FloatingClearance
import com.essage.app.ui.SharedBounds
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
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Conversation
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
            drafts = app.data.drafts,
        )
    }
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
    return remember(viewModel, snackbar) {
        ThreadActions(
            // The undo window is timed by the snackbar (which stretches it for screen readers).
            // Leaving the screen cancels it, and a cancelled window commits like an expired one.
            delete = { item ->
                val threadId = item.threadId
                viewModel.requestDelete(item)
                scope.launch {
                    var undone = false
                    try {
                        undone = snackbar.show(
                            message = res.getString(R.string.inbox_snack_deleted, item.conversation.title),
                            actionLabel = res.getString(R.string.inbox_undo),
                            durationMillis = UNDO_WINDOW_MILLIS,
                        )
                    } finally {
                        if (undone) viewModel.undoDelete(threadId) else viewModel.commitDelete(threadId)
                    }
                }
            },
            archive = { item ->
                viewModel.archive(item)
                scope.launch {
                    if (snackbar.show(res.getString(R.string.inbox_snack_archived, item.conversation.title), res.getString(R.string.inbox_undo), UNDO_WINDOW_MILLIS)) {
                        viewModel.unarchive(item)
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
    onOpenConversation: (Conversation) -> Unit,
    onNewMessage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenArchived: () -> Unit,
    onOpenAgent: (Long) -> Unit = {},
    onEditAgent: (Long) -> Unit = {},
) {
    val viewModel = inboxViewModel()
    val app = LocalContext.current.essageApp
    val agentThreads = remember { app.agentStore.threads() }
    val storedAgents by agentThreads.collectAsStateWithLifecycle(initialValue = emptyList())
    val busyAgents by app.agents.busy.collectAsStateWithLifecycle()
    val agents = remember(storedAgents, busyAgents) { storedAgents.map { it.copy(busy = it.agent.id in busyAgents) } }
    var agentsOnly by rememberSaveable { mutableStateOf(false) }
    var agentMenu by remember { mutableStateOf<AgentThread?>(null) }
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
        onSelectFilter = { filter ->
            agentsOnly = filter == InboxFilter.Agents
            if (!agentsOnly) viewModel.setFilter(filter)
        },
        onLongPress = { menuFor = it },
        onArchive = actions.archive,
        onDelete = actions.delete,
        onMarkAllRead = {
            val count = (state.pinned + state.items).count { it.conversation.unreadCount > 0 } +
                state.archived.count { it.conversation.unreadCount > 0 }
            viewModel.markAllRead()
            val unreadAgents = agents.filter { it.unread > 0 }
            if (unreadAgents.isNotEmpty()) {
                app.appScope.launch(Dispatchers.IO) { unreadAgents.forEach { app.agentStore.markRead(it.agent.id) } }
                unreadAgents.forEach { app.agentNotifier.cancelChat(it.agent.id) }
            }
            val total = count + unreadAgents.size
            scope.launch {
                snackbar.show(res.getQuantityString(R.plurals.inbox_marked_read, total, total))
            }
        },
        agents = agents,
        agentsOnly = agentsOnly && agents.isNotEmpty(),
        onOpenAgent = onOpenAgent,
        onAgentLongPress = { agentMenu = it },
    )

    agentMenu?.let { thread ->
        val id = thread.agent.id
        AgentRowDialog(
            thread = thread,
            onDismiss = { agentMenu = null },
            onSettings = {
                agentMenu = null
                onEditAgent(id)
            },
            onToggleMute = {
                agentMenu = null
                app.appScope.launch(Dispatchers.IO) { app.agentStore.setMuted(id, !thread.agent.muted) }
            },
            onMarkRead = {
                agentMenu = null
                app.appScope.launch(Dispatchers.IO) { app.agentStore.markRead(id) }
                app.agentNotifier.cancelChat(id)
            },
        )
    }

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
    onOpenConversation: (Conversation) -> Unit,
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
    /** Your agents, mixed into the list by their latest message like any conversation. */
    agents: List<AgentThread> = emptyList(),
    /** The Agents chip is on: only agents show. */
    agentsOnly: Boolean = false,
    onOpenAgent: (Long) -> Unit = {},
    onAgentLongPress: (AgentThread) -> Unit = {},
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
    val unread = remember(state.pinned, state.items, agents) {
        (state.pinned + state.items).count { it.conversation.unreadCount > 0 } + agents.count { it.unread > 0 }
    }
    val filter = if (agentsOnly) InboxFilter.Agents else state.filter
    val filters = remember(state.filters, agents.isNotEmpty()) {
        if (agents.isEmpty()) state.filters else listOf(InboxFilter.All, InboxFilter.Agents) + state.filters.filter { it != InboxFilter.All }
    }
    val pinned = if (agentsOnly) emptyList() else state.pinned
    // Agents sit among the threads by time; under any chip but All and Agents they stay out.
    val shownAgents = when {
        agentsOnly || filter == InboxFilter.All -> agents
        filter == InboxFilter.Unread -> agents.filter { it.unread > 0 }
        else -> emptyList()
    }
    val rows = remember(state.items, shownAgents, agentsOnly) {
        InboxRows.merge(if (agentsOnly) emptyList() else state.items, shownAgents)
    }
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
        pendingOpen[0] = openScope.launch {
            if (!ready) {
                withFrameNanos { }
                withFrameNanos { }
            }
            onOpenConversation(item.conversation)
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
                    // Runs of texts between agents keep their swipe actions and entrances.
                    rows.forEach { run ->
                        when (run) {
                            is InboxRows.Run.Threads -> threadRows(
                                items = run.items,
                                now = state.now,
                                reduced = reduced,
                                onOpen = openRow,
                                onLongPress = onLongPress,
                                startAction = rowStart,
                                endAction = rowEnd,
                                entranceIndex = entranceIndex,
                                shared = sharedRow,
                            )
                            is InboxRows.Run.Agent -> item(key = "agent-${run.thread.agent.id}", contentType = "agent") {
                                Box(
                                    Modifier.animateItem(
                                        fadeInSpec = if (reduced) null else EssageMotion.snappy(),
                                        placementSpec = if (reduced) null else EssageMotion.standard(),
                                        fadeOutSpec = if (reduced) null else EssageMotion.snappy(),
                                    ),
                                ) {
                                    AgentInboxRow(
                                        thread = run.thread,
                                        now = state.now,
                                        onClick = { onOpenAgent(run.thread.agent.id) },
                                        onLongClick = { onAgentLongPress(run.thread) },
                                    )
                                }
                            }
                        }
                    }
                    if (showArchiveEntry) {
                        item(key = "archived-entry", contentType = "archived") {
                            ArchivedEntry(
                                count = state.archived.size,
                                unread = state.archived.sumOf { it.conversation.unreadCount },
                                onClick = onOpenArchived,
                                modifier = Modifier.animateItem(),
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
                    enter = fadeIn(EssageMotion.snappy()) + scaleIn(EssageMotion.bouncy(), initialScale = 0.6f),
                    exit = fadeOut(EssageMotion.snappy()) + scaleOut(EssageMotion.snappy(), targetScale = 0.6f),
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
            if (state.pinned.isNotEmpty() || state.items.isNotEmpty() || agents.isNotEmpty() || state.loading) {
                EssageFab(
                    text = stringResource(R.string.inbox_new_message),
                    glyph = GlyphType.Compose,
                    expanded = fabExpanded,
                    onClick = onNewMessage,
                )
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
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = spacing.gutter, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
    ) {
        filters.forEach { filter ->
            Tag(text = stringResource(filter.label), selected = filter == selected, onClick = { onSelect(filter) })
        }
    }
}
