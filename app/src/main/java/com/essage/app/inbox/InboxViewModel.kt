package com.essage.app.inbox

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.Drafts
import com.essage.core.data.SpamLists
import com.essage.core.data.SpamMark
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class InboxUiState(
    val loading: Boolean = true,
    /** The chip in effect (a chip that emptied out falls back to All). */
    val filter: InboxFilter = InboxFilter.All,
    /** Chips worth showing: All plus every section with threads in it. */
    val filters: List<InboxFilter> = listOf(InboxFilter.All),
    /** Pinned threads matching [filter], in pin order. */
    val pinned: List<InboxItem> = emptyList(),
    /** Everything else matching [filter], newest first. */
    val items: List<InboxItem> = emptyList(),
    /** Archived threads, newest first (unfiltered). */
    val archived: List<InboxItem> = emptyList(),
    /** When the lists were built, and again each local midnight; rows format their times against it. */
    val now: Long = 0L,
    /** Threads with unread messages across the whole inbox, whatever [filter] is (what the Unread chip lists). */
    val unreadThreads: Int = 0,
)

/**
 * Inbox and archive, filtered from the process-wide [InboxSource]. Pins, archive and mutes come
 * from core:data's [ConversationPrefs]. The first state is built straight from what the source
 * already holds, so a screen that opens on a loaded inbox never draws a loading frame.
 *
 * @param commitScope outlives the screen, so a delete whose undo window closed still finishes
 * when the user has already moved on (the application scope).
 */
class InboxViewModel(
    private val source: InboxSource,
    private val repository: MessagesRepository,
    private val prefs: ConversationPrefs,
    private val spam: SpamLists,
    private val commitScope: CoroutineScope,
    private val onThreadDeleted: (Long) -> Unit = {},
    /** After "Mark all read": drop the threads' notifications. */
    private val onAllRead: () -> Unit = {},
    /** After one thread was marked read: drop its notification. Runs off the main thread. */
    private val onThreadRead: (Long) -> Unit = {},
    /** Drafts of deleted threads go with them; null keeps them. */
    private val drafts: Drafts? = null,
) : ViewModel() {
    private val selectedFilter = MutableStateFlow(InboxFilter.All)

    /** Swiped away, undo still possible: hidden but not deleted yet. */
    private val pendingDeletes = MutableStateFlow<Set<Long>>(emptySet())

    /** Deleted, but the provider may not have reported it yet: kept hidden to avoid a flash. */
    private val deleted = MutableStateFlow<Set<Long>>(emptySet())

    /** Moving between inbox and archive; hidden from the list they leave until the store agrees. */
    private val archiving = MutableStateFlow<Set<Long>>(emptySet())
    private val unarchiving = MutableStateFlow<Set<Long>>(emptySet())

    private val hidden = combine(pendingDeletes, deleted, archiving, unarchiving) { pending, gone, toArchive, fromArchive ->
        Hidden(pending + gone, toArchive, fromArchive)
    }

    /**
     * Emits at the start and each time the local date changes, so the state is built again and rows
     * show "Tue" rather than "09:41" after midnight. Row times only change with the date; checking
     * every minute (not sleeping until midnight) also catches a changed clock or time zone.
     */
    private val dayChanges: Flow<Unit> = flow {
        var day = LocalDate.now()
        emit(Unit)
        while (true) {
            delay(CLOCK_CHECK_MILLIS)
            val current = LocalDate.now()
            if (current != day) {
                day = current
                emit(Unit)
            }
        }
    }

    val state: StateFlow<InboxUiState> = combine(source.lists.filterNotNull(), selectedFilter, hidden, dayChanges) { lists, selected, hide, _ ->
        forgetSettled(lists)
        build(lists, selected, hide)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            source.lists.value?.let { build(it, InboxFilter.All, Hidden.NONE) } ?: InboxUiState(),
        )

    private fun build(lists: InboxLists, selected: InboxFilter, hide: Hidden): InboxUiState {
        val pinned = lists.pinned.filter { it.threadId !in hide.everywhere && it.threadId !in hide.fromInbox }
        val inbox = lists.inbox.filter { it.threadId !in hide.everywhere && it.threadId !in hide.fromInbox }
        val archived = lists.archived.filter { it.threadId !in hide.everywhere && it.threadId !in hide.fromArchive }
        val filters = InboxClassifier.available(pinned + inbox, selected)
        val filter = InboxClassifier.effective(selected, filters)
        val shownPinned = InboxClassifier.filter(pinned, filter, lists.hideCodes)
        val shownInbox = InboxClassifier.filter(inbox, filter, lists.hideCodes)
        // Under Spam the user asked to see the spam: rows show the texts themselves, not the note.
        val reveal = filter == InboxFilter.Spam
        return InboxUiState(
            loading = false,
            filter = filter,
            filters = filters,
            pinned = if (reveal) shownPinned.map { it.revealed() } else shownPinned,
            items = if (reveal) shownInbox.map { it.revealed() }.sortedByDescending { it.sortMillis } else shownInbox,
            archived = archived,
            now = System.currentTimeMillis(),
            unreadThreads = (pinned + inbox).count { InboxClassifier.matches(it, InboxFilter.Unread) },
        )
    }

    /**
     * Drops optimistic entries once the lists they hide things from agree with them: deletions
     * the provider no longer lists, moves that have landed. Judged against the same lists this
     * state is built from, so a hidden thread never flashes back for a frame. A change here
     * re-runs the state with identical lists, which then finds nothing more to drop. Saved lists
     * (before the live ones arrive) prove nothing and are skipped.
     */
    private fun forgetSettled(lists: InboxLists) {
        if (!source.live) return
        val archivedIds = lists.archived.mapTo(HashSet()) { it.threadId }
        val present = HashSet<Long>(archivedIds).apply {
            lists.pinned.mapTo(this) { it.threadId }
            lists.inbox.mapTo(this) { it.threadId }
        }
        deleted.update { ids -> ids.filterTo(HashSet()) { it in present } }
        archiving.update { ids -> ids.filterTo(HashSet()) { it in present && it !in archivedIds } }
        unarchiving.update { ids -> ids.filterTo(HashSet()) { it in archivedIds } }
    }

    /**
     * "Report spam" ([isSpam]): the sender goes on the spam numbers list, and the ad filter learns the
     * thread's texts as ones to hide. "Not spam": the sender goes on the allow list and off the spam
     * numbers list, and the filter learns to keep its texts. The inbox re-sorts on its own. The
     * result is what [undoJudgeSpam] takes back.
     */
    fun judgeSpam(item: InboxItem, isSpam: Boolean): Deferred<SpamMark?> = commitScope.async {
        val address = item.addresses.singleOrNull() ?: return@async null
        try {
            spam.judgeThread(repository, item.threadId, address, isSpam)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.e(TAG, if (isSpam) "Report spam failed" else "Not spam failed", e)
            null
        }
    }

    /** Takes back a [judgeSpam], once it is through. */
    fun undoJudgeSpam(mark: Deferred<SpamMark?>) {
        write("Undo spam") { mark.await()?.let { spam.undo(it) } }
    }

    fun setFilter(value: InboxFilter) {
        selectedFilter.value = value
    }

    /** Hides the thread at once; [commitDelete] or [undoDelete] decides its fate. */
    fun requestDelete(threadId: Long) {
        pendingDeletes.update { it + threadId }
    }

    /** Addresses of threads waiting on undo, so their draft goes with them. */
    private val pendingAddresses = java.util.concurrent.ConcurrentHashMap<Long, List<String>>()

    /** Titles of threads waiting on undo, so a recreated screen can offer the undo again. */
    private val pendingTitles = java.util.concurrent.ConcurrentHashMap<Long, String>()

    /** [requestDelete] that also forgets the thread's draft when the delete goes through. */
    fun requestDelete(item: InboxItem) {
        pendingAddresses[item.threadId] = item.addresses
        pendingTitles[item.threadId] = item.conversation.title
        requestDelete(item.threadId)
    }

    private val _deleteFailures = Channel<Long>(Channel.BUFFERED)

    /**
     * Thread ids whose delete did not happen (the store removed nothing); the screen says so.
     * A channel, so a failure that lands while no screen is looking waits for the next one.
     */
    val deleteFailures: Flow<Long> = _deleteFailures.receiveAsFlow()

    /** Delete commits scheduled for after a screen went away, so a returning screen can take them over. */
    private val scheduledCommits = java.util.concurrent.ConcurrentHashMap<Long, Job>()

    /**
     * A new screen takes over the deletes still waiting on undo (thread id to title): their
     * scheduled commit is dropped, the screen times the undo itself again.
     */
    fun reclaimPendingDeletes(): Map<Long, String> {
        val waiting = pendingTitles.filterKeys { it in pendingDeletes.value }
        waiting.keys.forEach { scheduledCommits.remove(it)?.cancel() }
        return waiting
    }

    /**
     * The screen that showed the undo went away (rotation, navigation) before the window ended:
     * finish the delete here once it has, unless it was undone meanwhile.
     */
    fun commitDeleteAfter(threadId: Long, delayMillis: Long) {
        val job = viewModelScope.launch {
            delay(delayMillis)
            scheduledCommits.remove(threadId)
            commitDelete(threadId)
        }
        scheduledCommits.put(threadId, job)?.cancel()
    }

    fun undoDelete(threadId: Long) {
        scheduledCommits.remove(threadId)?.cancel()
        pendingAddresses.remove(threadId)
        pendingTitles.remove(threadId)
        pendingDeletes.update { it - threadId }
    }

    /** Deletes for real. Safe to call twice or after an undo (then it does nothing). */
    fun commitDelete(threadId: Long) {
        pendingTitles.remove(threadId)
        if (threadId !in pendingDeletes.value) return
        deleted.update { it + threadId }
        pendingDeletes.update { it - threadId }
        commitScope.launch {
            try {
                val addresses = (pendingAddresses.remove(threadId)).orEmpty()
                if (repository.deleteThread(threadId)) {
                    prefs.forget(threadId)
                    drafts?.clear(threadId, addresses)
                    onThreadDeleted(threadId)
                } else {
                    // Nothing was removed: the thread comes back and the user is told, not shown a deletion.
                    Log.w(TAG, "Delete removed nothing for thread $threadId")
                    deleteFailed(threadId)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Delete failed", e)
                deleteFailed(threadId)
            }
        }
    }

    private fun deleteFailed(threadId: Long) {
        deleted.update { it - threadId }
        _deleteFailures.trySend(threadId)
    }

    /** Read <-> unread. */
    fun toggleRead(item: InboxItem) {
        val threadId = item.threadId
        val unread = item.conversation.unreadCount > 0
        viewModelScope.launch {
            try {
                if (unread) {
                    repository.markThreadRead(threadId)
                    // Read here, so its notification has no reason to stay.
                    withContext(Dispatchers.IO) { onThreadRead(threadId) }
                } else {
                    repository.markThreadUnread(threadId)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Read toggle failed", e)
            }
        }
    }

    /** Every thread read at once, archived and spam included; their notifications go too. */
    fun markAllRead() {
        write("Mark all read") {
            repository.markAllRead()
            onAllRead()
        }
    }

    fun togglePin(item: InboxItem) {
        write("Pin") { if (item.isPinned) prefs.unpin(item.threadId) else prefs.pin(item.threadId, item.addresses) }
    }

    /** Moves the thread to the archive at once (the list hides it before the store answers). */
    fun archive(item: InboxItem) {
        val threadId = item.threadId
        archiving.update { it + threadId }
        write("Archive", onError = { archiving.update { it - threadId } }) { prefs.archive(threadId, item.addresses) }
    }

    fun unarchive(item: InboxItem) {
        val threadId = item.threadId
        unarchiving.update { it + threadId }
        write("Unarchive", onError = { unarchiving.update { it - threadId } }) { prefs.unarchive(threadId) }
    }

    /** Undo of [archive]: back to the inbox, and back among the pins if it was pinned (archiving unpins). */
    fun undoArchive(item: InboxItem) {
        val threadId = item.threadId
        unarchiving.update { it + threadId }
        write("Undo archive", onError = { unarchiving.update { it - threadId } }) {
            prefs.unarchive(threadId)
            if (item.isPinned) prefs.pin(threadId, item.addresses)
        }
    }

    private fun write(what: String, onError: () -> Unit = {}, block: suspend () -> Unit) {
        commitScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "$what failed", e)
                onError()
            }
        }
    }

    override fun onCleared() {
        // The screen is gone for good: whatever is still waiting on undo goes through.
        pendingDeletes.value.forEach(::commitDelete)
    }

    private data class Hidden(val everywhere: Set<Long>, val fromInbox: Set<Long>, val fromArchive: Set<Long>) {
        companion object {
            val NONE = Hidden(emptySet(), emptySet(), emptySet())
        }
    }

    private companion object {
        const val TAG = "Inbox"
        const val CLOCK_CHECK_MILLIS = 60_000L
    }
}
