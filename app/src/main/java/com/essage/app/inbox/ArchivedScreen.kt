package com.essage.app.inbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.ui.LargeTitleScaffold
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageFab
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.telephony.Conversation

/**
 * Archived threads, same rows as the inbox. Swipe toward the end edge brings a thread back to the
 * inbox; toward the start deletes it with undo. A new message un-archives a thread by itself.
 */
@Composable
fun ArchivedScreen(
    onBack: () -> Unit,
    onOpenConversation: (Conversation) -> Unit,
) {
    val viewModel = inboxViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val actions = rememberThreadActions(viewModel, snackbar)
    var menu by remember { mutableStateOf<ThreadMenuTarget?>(null) }
    var selection by rememberSaveable(stateSaver = ThreadSelection.Saver) { mutableStateOf(ThreadSelection.None) }
    ArchivedContent(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        onOpenConversation = onOpenConversation,
        onLongPress = { menu = ThreadMenuTarget(listOf(it), bulk = false) },
        onUnarchive = { actions.unarchive(listOf(it)) },
        onDelete = { actions.delete(listOf(it)) },
        selection = selection,
        onSelectionChange = { selection = it },
        held = menu?.heldThread,
        onBulkActions = { menu = ThreadMenuTarget(it, bulk = true) },
    )
    ThreadMenuSheet(
        target = menu,
        archived = true,
        actions = actions,
        onDismiss = { menu = null },
        onSelect = { selection = ThreadSelection.startWith(it.threadId) },
        onActed = { selection = ThreadSelection.None },
    )
}

/** The archive as drawn from [state]; menus and undo live in [ArchivedScreen]. */
@Composable
internal fun ArchivedContent(
    state: InboxUiState,
    snackbar: EssageSnackbarHostState,
    onBack: () -> Unit,
    onOpenConversation: (Conversation) -> Unit,
    onLongPress: (InboxItem) -> Unit,
    onUnarchive: (InboxItem) -> Unit,
    onDelete: (InboxItem) -> Unit,
    selection: ThreadSelection = ThreadSelection.None,
    onSelectionChange: (ThreadSelection) -> Unit = {},
    /** The thread whose menu is open. */
    held: Long? = null,
    onBulkActions: (List<InboxItem>) -> Unit = {},
) {
    val reduced = EssageTheme.reducedMotion
    val selecting = selection.active
    val listState = rememberLazyListState()
    val order = remember(state.archived) { state.archived.map { it.threadId } }
    val rowSelection = rememberRowSelection(selection, order, held, onSelectionChange)
    if (selecting && !state.loading) LaunchedEffect(order) { onSelectionChange(selection.retain(order)) }
    BackHandler(enabled = selecting) { onSelectionChange(ThreadSelection.None) }
    val count = state.archived.size
    // Threads present on the first load glide in one after another, after the title.
    val introKeys = remember(state.loading) {
        if (state.loading) emptyMap() else state.archived.take(EssageMotion.STAGGER_LIMIT).mapIndexed { i, it -> it.threadId to i }.toMap()
    }
    val played = remember { HashSet<Long>() }
    val unarchiveLabel = stringResource(R.string.inbox_unarchive)
    val deleteLabel = stringResource(R.string.inbox_delete)

    LargeTitleScaffold(
        title = stringResource(R.string.inbox_archived_title),
        subtitle = when {
            state.loading -> null
            count == 0 -> stringResource(R.string.inbox_archived_subtitle_empty)
            else -> pluralStringResource(R.plurals.inbox_conversations, count, count)
        },
        onBack = onBack,
        listState = listState,
        listModifier = Modifier.dragToSelect(listState, selection, order, onSelectionChange),
        replacementBar = if (selecting) {
            { backdrop, collapse ->
                ThreadSelectionBar(
                    count = selection.count,
                    allSelected = order.isNotEmpty() && selection.ids.containsAll(order),
                    collapse = collapse,
                    backdrop = backdrop,
                    onClose = { onSelectionChange(ThreadSelection.None) },
                    onToggleAll = { onSelectionChange(selection.toggleAll(order)) },
                )
            }
        } else {
            null
        },
        overlay = {
            Column(Modifier.align(Alignment.BottomEnd), horizontalAlignment = Alignment.End) {
                EssageSnackbarHost(state = snackbar)
                // The archive has no button of its own to turn into this one: it pops up.
                AnimatedVisibility(
                    visible = selecting,
                    enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
                        scaleIn(EssageMotion.expressive<Float>().orSnap(reduced), initialScale = 0.5f),
                    exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
                        scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.5f),
                ) {
                    EssageFab(
                        text = stringResource(R.string.inbox_bulk_actions),
                        glyph = GlyphType.Checklist,
                        expanded = true,
                        // Selecting ends with none selected: it leaves as it was.
                        enabled = !selecting || selection.count > 0,
                        nudge = selection.count,
                        onClick = { if (selecting) onBulkActions(state.archived.filter { it.threadId in selection }) },
                        modifier = Modifier.padding(top = EssageTheme.spacing.m),
                    )
                }
            }
        },
    ) {
        when {
            state.loading -> item(key = "loading") { SkeletonRows() }
            state.archived.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.inbox_archived_empty_title),
                    detail = stringResource(R.string.inbox_archived_empty_detail),
                    glyph = GlyphType.Archive,
                    modifier = Modifier.padding(top = EssageTheme.spacing.xl),
                )
            }
            else -> {
                item(key = "gap") { Spacer(Modifier.height(EssageTheme.spacing.s)) }
                threadRows(
                    items = state.archived,
                    now = state.now,
                    reduced = reduced,
                    onOpen = { onOpenConversation(it.conversation) },
                    onLongPress = onLongPress,
                    startAction = { item ->
                        SwipeAction(
                            label = unarchiveLabel,
                            glyph = GlyphType.Unarchive,
                            tone = SwipeTone.Accent,
                            dismisses = true,
                            onSwipe = { onUnarchive(item) },
                        )
                    },
                    endAction = { item ->
                        SwipeAction(
                            label = deleteLabel,
                            glyph = GlyphType.Trash,
                            tone = SwipeTone.Danger,
                            dismisses = true,
                            onSwipe = { onDelete(item) },
                        )
                    },
                    entranceIndex = { item, _ ->
                        introKeys[item.threadId]?.takeIf { played.add(item.threadId) }?.plus(1)
                    },
                    selection = rowSelection,
                )
            }
        }
    }
}
