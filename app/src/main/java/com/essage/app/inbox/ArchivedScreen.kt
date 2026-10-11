package com.essage.app.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.ui.BackTopBar
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeTone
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

    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Column(Modifier.fillMaxSize()) {
            BackTopBar(title = "Archived", onBack = onBack)
            when {
                state.loading -> SkeletonRows(Modifier.weight(1f))
                state.archived.isEmpty() -> EmptyState(
                    title = "Nothing archived.",
                    detail = "Swipe a thread in the inbox to tuck it away here",
                    modifier = Modifier.weight(1f),
                )
                else -> {
                    val navBars = WindowInsets.navigationBars.asPaddingValues()
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = navBars.calculateBottomPadding() + EssageTheme.spacing.xxxl),
                    ) {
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
                        )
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
