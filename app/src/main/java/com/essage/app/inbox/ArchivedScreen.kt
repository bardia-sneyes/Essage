package com.essage.app.inbox

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.ui.LargeTitleScaffold
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeTone
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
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
    var menuFor by remember { mutableStateOf<InboxItem?>(null) }
    var pendingDelete by remember { mutableStateOf<InboxItem?>(null) }
    ArchivedContent(
        state = state,
        snackbar = snackbar,
        onBack = onBack,
        onOpenConversation = onOpenConversation,
        onLongPress = { menuFor = it },
        onUnarchive = actions.unarchive,
        onDelete = actions.delete,
    )

    menuFor?.let { item ->
        ThreadActionsDialog(
            item = item,
            archived = true,
            onDismiss = { menuFor = null },
            onTogglePin = {},
            onToggleRead = {
                menuFor = null
                viewModel.toggleRead(item)
            },
            onToggleArchive = {
                menuFor = null
                actions.unarchive(item)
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
) {
    val reduced = EssageTheme.reducedMotion
    val count = state.archived.size
    // Threads present on the first load glide in one after another, after the title.
    val introKeys = remember(state.loading) {
        if (state.loading) emptyMap() else state.archived.take(EssageMotion.STAGGER_LIMIT).mapIndexed { i, it -> it.threadId to i }.toMap()
    }
    val played = remember { HashSet<Long>() }

    LargeTitleScaffold(
        title = "Archived",
        subtitle = when {
            state.loading -> null
            count == 0 -> "Nothing tucked away"
            count == 1 -> "1 conversation"
            else -> "$count conversations"
        },
        onBack = onBack,
        overlay = { EssageSnackbarHost(state = snackbar) },
    ) {
        when {
            state.loading -> item(key = "loading") { SkeletonRows() }
            state.archived.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = "Nothing archived",
                    detail = "Swipe a thread in the inbox to tuck it away here",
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
                            label = "Unarchive",
                            glyph = GlyphType.Archive,
                            tone = SwipeTone.Accent,
                            dismisses = true,
                            onSwipe = { onUnarchive(item) },
                        )
                    },
                    endAction = { item ->
                        SwipeAction(
                            label = "Delete",
                            glyph = GlyphType.Trash,
                            tone = SwipeTone.Danger,
                            dismisses = true,
                            onSwipe = { onDelete(item) },
                        )
                    },
                    entranceIndex = { item, _ ->
                        introKeys[item.threadId]?.takeIf { played.add(item.threadId) }?.plus(1)
                    },
                )
            }
        }
    }
}
