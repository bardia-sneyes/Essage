package com.essage.app.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedKeys
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTopBar
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.ListRow
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Conversation
import kotlinx.coroutines.launch

/** How long a swiped-away thread can still be brought back. */
private const val UNDO_WINDOW_MILLIS = 5_000L

/** One inbox view model per screen; the archive gets its own instance of the same class. */
@Composable
internal fun inboxViewModel(): InboxViewModel {
    val app = LocalContext.current.essageApp
    return viewModel {
        InboxViewModel(
            repository = app.telephony.repository,
            prefs = app.data.conversations,
            commitScope = app.appScope,
            onThreadDeleted = app.notifier::cancelThread,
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
    return remember(viewModel, snackbar) {
        ThreadActions(
            // The undo window is timed by the snackbar (which stretches it for screen readers).
            // Leaving the screen cancels it, and a cancelled window commits like an expired one.
            delete = { item ->
                val threadId = item.threadId
                viewModel.requestDelete(threadId)
                scope.launch {
                    var undone = false
                    try {
                        undone = snackbar.show(
                            message = "Deleted ${item.conversation.title}",
                            actionLabel = "Undo",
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
                    if (snackbar.show("Archived ${item.conversation.title}", "Undo", UNDO_WINDOW_MILLIS)) {
                        viewModel.unarchive(item)
                    }
                }
            },
            unarchive = { item ->
                viewModel.unarchive(item)
                scope.launch {
                    if (snackbar.show("Moved ${item.conversation.title} to inbox", "Undo", UNDO_WINDOW_MILLIS)) {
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
) {
    val viewModel = inboxViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val actions = rememberThreadActions(viewModel, snackbar)
    var menuFor by remember { mutableStateOf<InboxItem?>(null) }
    var pendingDelete by remember { mutableStateOf<InboxItem?>(null) }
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
) {
    val reduced = EssageTheme.reducedMotion

    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            EssageTopBar(title = "Essage") {
                SharedBounds(SharedKeys.SEARCH) { shared ->
                    GlyphButton(type = GlyphType.Search, label = "Search", onClick = onOpenSearch, modifier = shared)
                }
                GlyphButton(type = GlyphType.Plus, label = "New message", onClick = onNewMessage, accent = true)
                GlyphButton(type = GlyphType.Settings, label = "Settings", onClick = onOpenSettings)
            }
            if (state.filters.size > 1) {
                FilterRow(filters = state.filters, selected = state.filter, onSelect = onSelectFilter)
            }
            Rule(thickness = EssageTheme.stroke.hairline)

            if (state.loading) {
                SkeletonRows(Modifier.weight(1f))
            } else {
                val navBars = WindowInsets.navigationBars.asPaddingValues()
                val showArchiveEntry = state.filter == InboxFilter.All && state.archived.isNotEmpty()
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = navBars.calculateBottomPadding() + EssageTheme.spacing.xxxl),
                ) {
                    val rowStart: (InboxItem) -> SwipeAction = { item ->
                        SwipeAction(
                            label = "Archive",
                            glyph = GlyphType.Archive,
                            tone = SwipeTone.Accent,
                            dismisses = true,
                            onSwipe = { onArchive(item) },
                        )
                    }
                    val rowEnd: (InboxItem) -> SwipeAction = { item ->
                        SwipeAction(
                            label = "Delete",
                            glyph = GlyphType.Trash,
                            tone = SwipeTone.Danger,
                            dismisses = true,
                            onSwipe = { onDelete(item) },
                        )
                    }
                    if (state.pinned.isNotEmpty()) {
                        listLabel("label-pinned", "Pinned")
                        threadRows(
                            items = state.pinned,
                            now = state.now,
                            reduced = reduced,
                            onOpen = { onOpenConversation(it.conversation) },
                            onLongPress = onLongPress,
                            startAction = rowStart,
                            endAction = rowEnd,
                        )
                        if (state.items.isNotEmpty()) listLabel("label-inbox", "Inbox")
                    }
                    if (state.pinned.isEmpty() && state.items.isEmpty()) {
                        item(key = "empty", contentType = "empty") {
                            EmptyState(
                                title = if (state.filter == InboxFilter.All) "Nothing here." else "No ${state.filter.label} threads.",
                                detail = "Texts you send and receive land here",
                                action = if (state.filter == InboxFilter.All) {
                                    { EssageButton(text = "New message", onClick = onNewMessage, style = EssageButtonStyle.Accent) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    threadRows(
                        items = state.items,
                        now = state.now,
                        reduced = reduced,
                        onOpen = { onOpenConversation(it.conversation) },
                        onLongPress = onLongPress,
                        startAction = rowStart,
                        endAction = rowEnd,
                    )
                    if (showArchiveEntry) {
                        item(key = "archived-entry", contentType = "archived") {
                            ListRow(
                                title = "Archived",
                                subtitle = "${state.archived.size} " + if (state.archived.size == 1) "THREAD" else "THREADS",
                                leading = { Glyph(GlyphType.Archive) },
                                trailing = {
                                    val unread = state.archived.sumOf { it.conversation.unreadCount }
                                    if (unread > 0) Counter(unread)
                                },
                                onClick = onOpenArchived,
                                modifier = Modifier
                                    .animateItem()
                                    .padding(horizontal = EssageTheme.spacing.l),
                            )
                        }
                    }
                }
            }
        }
        EssageSnackbarHost(
            state = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(EssageTheme.spacing.l),
        )
    }
}

@Composable
internal fun DeleteThreadDialog(item: InboxItem, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    ConfirmDialog(
        title = "Delete thread?",
        message = "Every message with ${item.conversation.title} is removed from this phone.",
        confirmLabel = "Delete",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

@Composable
private fun FilterRow(filters: List<InboxFilter>, selected: InboxFilter, onSelect: (InboxFilter) -> Unit) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = spacing.l, vertical = spacing.m),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        filters.forEach { filter ->
            Tag(text = filter.label, selected = filter == selected, onClick = { onSelect(filter) })
        }
    }
}
