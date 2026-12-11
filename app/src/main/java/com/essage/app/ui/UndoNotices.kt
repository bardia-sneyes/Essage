package com.essage.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.core.designsystem.component.EssageSnackbarHostState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate

/** How long an "Undo" stays on screen. */
const val UNDO_WINDOW_MILLIS = 5_000L

/** "Canceled", "Moved to spam"...: something that is done and can still be taken back. */
class UndoNotice(
    val message: String,
    /** The chance to undo has passed: clean up what was kept for it. */
    val expired: () -> Unit = {},
    val undo: () -> Unit,
)

/**
 * The one thing a screen's view model can still undo. It lives in the view model, so a rotation
 * shows it again instead of losing it; each notice ends exactly once, undone or expired.
 */
class UndoNotices {
    private val _current = MutableStateFlow<UndoNotice?>(null)
    val current: StateFlow<UndoNotice?> = _current.asStateFlow()

    /** Offers [notice]; the one it takes the place of has expired. */
    fun offer(notice: UndoNotice) {
        _current.getAndUpdate { notice }?.expired?.invoke()
    }

    /** [notice] left the screen. Does nothing when it ended already. */
    fun settle(notice: UndoNotice, undone: Boolean) {
        if (_current.compareAndSet(notice, null)) if (undone) notice.undo() else notice.expired()
    }

    /** The screen is gone for good. */
    fun close() {
        _current.getAndUpdate { null }?.expired?.invoke()
    }
}

/** Shows what [notices] offers on [snackbar], with Undo. */
@Composable
fun ShowUndoNotices(notices: UndoNotices, snackbar: EssageSnackbarHostState) {
    val notice by notices.current.collectAsStateWithLifecycle()
    val undo = stringResource(R.string.inbox_undo)
    LaunchedEffect(notice) {
        val shown = notice ?: return@LaunchedEffect
        notices.settle(shown, undone = snackbar.show(shown.message, undo, UNDO_WINDOW_MILLIS))
    }
}
