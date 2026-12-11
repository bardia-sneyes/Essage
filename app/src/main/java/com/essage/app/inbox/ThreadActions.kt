package com.essage.app.inbox

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.essage.app.R
import com.essage.app.conversation.MuteDuration
import com.essage.app.ui.UNDO_WINDOW_MILLIS
import com.essage.app.util.copySensitive
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.SnackbarTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * What can be done to threads from a list of them, one or many at a time: from a swipe, the menu a
 * held row opens, or the bulk menu. Each says what it did once, and takes it all back with one Undo.
 */
internal interface ThreadActions {
    fun pin(item: InboxItem, pinned: Boolean)
    fun markRead(items: List<InboxItem>, read: Boolean)
    fun mute(items: List<InboxItem>, duration: MuteDuration)
    fun unmute(items: List<InboxItem>)
    fun copyCode(item: InboxItem)
    fun archive(items: List<InboxItem>)
    fun unarchive(items: List<InboxItem>)
    fun judgeSpam(items: List<InboxItem>, isSpam: Boolean)
    fun block(items: List<InboxItem>, delete: Boolean)
    fun unblock(item: InboxItem)
    fun delete(items: List<InboxItem>)
    suspend fun isBlocked(item: InboxItem): Boolean
}

@Composable
internal fun rememberThreadActions(viewModel: InboxViewModel, snackbar: EssageSnackbarHostState): ThreadActions {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val actions = remember(viewModel, snackbar, context) { InboxThreadActions(viewModel, snackbar, scope, context) }
    // A rotation rebuilds the screen but not the view model: offer the undo again for deletes
    // that are still waiting.
    LaunchedEffect(actions) { actions.resumeDeletes() }
    // A delete the store did not carry out: say so (the thread is back in the list).
    LaunchedEffect(viewModel, snackbar) {
        viewModel.deleteFailures.collect {
            snackbar.show(context.resources.getString(R.string.inbox_snack_delete_failed), tone = SnackbarTone.Danger)
        }
    }
    return actions
}

private class InboxThreadActions(
    private val viewModel: InboxViewModel,
    private val snackbar: EssageSnackbarHostState,
    private val scope: CoroutineScope,
    private val context: Context,
) : ThreadActions {
    private val res = context.resources

    /** "Ada", or "5 conversations". */
    private fun named(items: List<InboxItem>): String = named(items.size) { items.first().conversation.title }

    private inline fun named(count: Int, title: () -> String): String =
        if (count == 1) title() else res.getQuantityString(R.plurals.inbox_conversations, count, count)

    private fun senders(items: List<InboxItem>): String =
        if (items.size == 1) items.first().conversation.title else res.getQuantityString(R.plurals.inbox_senders, items.size, items.size)

    private fun say(@StringRes message: Int, vararg args: Any, undo: (() -> Unit)? = null) {
        scope.launch { show(res.getString(message, *args), undo) }
    }

    private suspend fun show(message: String, undo: (() -> Unit)?) {
        if (undo == null) snackbar.show(message) else if (snackbar.show(message, res.getString(R.string.inbox_undo), UNDO_WINDOW_MILLIS)) undo()
    }

    override fun pin(item: InboxItem, pinned: Boolean) {
        viewModel.setPinned(item, pinned)
        say(if (pinned) R.string.inbox_snack_pinned else R.string.inbox_snack_unpinned, item.conversation.title) { viewModel.setPinned(item, !pinned) }
    }

    override fun markRead(items: List<InboxItem>, read: Boolean) {
        viewModel.markRead(items, read)
        // One row shows it itself; many may be out of sight.
        if (read && items.size > 1) {
            val count = items.count { it.conversation.unreadCount > 0 }
            scope.launch { show(res.getQuantityString(R.plurals.inbox_marked_read, count, count), undo = null) }
        }
    }

    override fun mute(items: List<InboxItem>, duration: MuteDuration) {
        // Those muted already keep the end they have, so an undo leaves them as they were.
        val changing = items.filterNot { it.isMuted }.ifEmpty { return }
        viewModel.mute(changing, duration)
        say(R.string.inbox_snack_muted, named(changing)) { viewModel.unmute(changing) }
    }

    override fun unmute(items: List<InboxItem>) {
        viewModel.unmute(items)
        say(R.string.inbox_snack_unmuted, named(items))
    }

    override fun copyCode(item: InboxItem) {
        val code = item.code ?: return
        copySensitive(context, code)
        // From Android 13 the system shows what was copied.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) say(R.string.inbox_code_copied)
    }

    override fun archive(items: List<InboxItem>) {
        viewModel.archive(items)
        say(R.string.inbox_snack_archived, named(items)) { viewModel.undoArchive(items) }
    }

    override fun unarchive(items: List<InboxItem>) {
        viewModel.unarchive(items)
        say(R.string.inbox_snack_moved_to_inbox, named(items)) { viewModel.archive(items) }
    }

    override fun judgeSpam(items: List<InboxItem>, isSpam: Boolean) {
        val judged = items.filter { it.sender != null }.ifEmpty { return }
        val marks = viewModel.judgeSpam(judged, isSpam)
        say(if (isSpam) R.string.inbox_snack_moved_to_spam else R.string.inbox_snack_not_spam, named(judged)) { viewModel.undoJudgeSpam(marks) }
    }

    /**
     * Blocks the senders of [items] and with [delete] deletes their threads too. Those leave the list
     * at once and wait on undo like any delete, so leaving the screen never strands a blocked sender's
     * thread half done; a thread whose sender could not be blocked comes back.
     */
    override fun block(items: List<InboxItem>, delete: Boolean) {
        val blocking = items.filter { it.sender != null }.ifEmpty { return }
        if (delete) viewModel.requestDelete(blocking)
        val result = viewModel.block(blocking)
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val outcome = try {
                result.await()
            } catch (e: CancellationException) {
                if (delete) viewModel.commitDeleteAfter(blocking.map { it.threadId }, UNDO_WINDOW_MILLIS)
                throw e
            }
            val (failed, done) = blocking.partition { it.sender in outcome.failed }
            if (delete) viewModel.undoDelete(failed.map { it.threadId })
            when {
                done.isEmpty() -> snackbar.show(res.getString(R.string.inbox_snack_block_failed, senders(failed)), tone = SnackbarTone.Danger)
                delete -> awaitDeleteUndo(done.map { it.threadId }, res.getString(R.string.inbox_snack_blocked_deleted, senders(done))) {
                    viewModel.unblock(outcome.added)
                }
                else -> show(res.getString(R.string.inbox_snack_blocked, senders(done))) { viewModel.unblock(outcome.added) }
            }
        }
    }

    override fun unblock(item: InboxItem) {
        viewModel.unblock(listOfNotNull(item.sender))
        say(R.string.inbox_snack_unblocked, item.conversation.title) { viewModel.block(listOf(item)) }
    }

    override fun delete(items: List<InboxItem>) {
        viewModel.requestDelete(items)
        // Undispatched, so a cancel right after still reaches awaitDeleteUndo's handler.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            awaitDeleteUndo(items.map { it.threadId }, res.getString(R.string.inbox_snack_deleted, named(items)))
        }
    }

    override suspend fun isBlocked(item: InboxItem): Boolean = viewModel.isBlocked(item)

    /** Deletes a screen before this one left waiting: one undo for all of them, as one snackbar shows at a time. */
    suspend fun resumeDeletes() {
        val waiting = viewModel.reclaimPendingDeletes()
        if (waiting.isEmpty()) return
        awaitDeleteUndo(waiting.keys.toList(), res.getString(R.string.inbox_snack_deleted, named(waiting.size) { waiting.values.first() }))
    }

    /**
     * Undo window of a pending delete, timed by the snackbar (which stretches it for screen
     * readers). Undone or expired decides it. If the screen goes away first (rotation), the view
     * model finishes the delete after the window instead of committing it on the spot.
     */
    private suspend fun awaitDeleteUndo(threadIds: List<Long>, message: String, undone: () -> Unit = {}) {
        val undo = try {
            snackbar.show(message = message, actionLabel = res.getString(R.string.inbox_undo), durationMillis = UNDO_WINDOW_MILLIS)
        } catch (e: CancellationException) {
            viewModel.commitDeleteAfter(threadIds, UNDO_WINDOW_MILLIS)
            throw e
        }
        if (undo) {
            viewModel.undoDelete(threadIds)
            undone()
        } else {
            viewModel.commitDelete(threadIds)
        }
    }
}
