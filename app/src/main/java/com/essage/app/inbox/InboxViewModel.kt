package com.essage.app.inbox

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.conversation.MuteDuration
import com.essage.core.data.Blocking
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.Drafts
import com.essage.core.data.SpamLists
import com.essage.core.data.SpamMark
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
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
    /** The block list; null blocks nothing. */
    private val blocking: Blocking? = null,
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
     * "Report spam" ([isSpam]): the senders go on the spam numbers list, and the ad filter learns the
     * threads' texts as ones to hide. "Not spam": they go on the allow list and off the spam numbers
     * list, and the filter learns to keep their texts. Groups are passed over. The inbox re-sorts on
     * its own. The result is what [undoJudgeSpam] takes back.
     */
    fun judgeSpam(items: List<InboxItem>, isSpam: Boolean): Deferred<List<SpamMark>> = commitScope.async {
        items.mapNotNull { item ->
            val address = item.sender ?: return@mapNotNull null
            attempt(if (isSpam) "Report spam" else "Not spam") { spam.judgeThread(repository, item.threadId, address, isSpam) }
        }
    }

    /** Takes back a [judgeSpam], once it is through: the last change first. */
    fun undoJudgeSpam(marks: Deferred<List<SpamMark>>) {
        commitScope.launch {
            marks.await().asReversed().forEach { mark -> attempt("Undo spam") { spam.undo(mark) } }
        }
    }

    /** What [block] did. */
    class Blocked(
        /** Newly blocked: what an undo unblocks. Senders blocked before are not among them. */
        val added: List<String>,
        /** Could not be blocked. */
        val failed: Set<String>,
    )

    /** Blocks the senders of the one-to-one threads among [items]. */
    fun block(items: List<InboxItem>): Deferred<Blocked> = commitScope.async {
        val added = ArrayList<String>()
        val failed = HashSet<String>()
        for (address in items.mapNotNull { it.sender }.distinct()) {
            val before = attempt("Block check") { blocking?.isBlocked(address) } == true
            when {
                before -> Unit
                attempt("Block") { blocking?.block(address) } == true -> added += address
                else -> failed += address
            }
        }
        Blocked(added, failed)
    }

    fun unblock(addresses: List<String>) {
        commitScope.launch { addresses.forEach { address -> attempt("Unblock") { blocking?.unblock(address) } } }
    }

    suspend fun isBlocked(item: InboxItem): Boolean {
        val address = item.sender ?: return false
        return attempt("Block check") { blocking?.isBlocked(address) } == true
    }

    fun setFilter(value: InboxFilter) {
        selectedFilter.value = value
    }

    /** Addresses of threads waiting on undo, so their draft goes with them. */
    private val pendingAddresses = java.util.concurrent.ConcurrentHashMap<Long, List<String>>()

    /** Titles of threads waiting on undo, so a recreated screen can offer the undo again. */
    private val pendingTitles = java.util.concurrent.ConcurrentHashMap<Long, String>()

    /**
     * Hides the threads at once; [commitDelete] or [undoDelete] decides their fate. Their drafts are
     * forgotten with them when the delete goes through.
     */
    fun requestDelete(items: List<InboxItem>) {
        items.forEach { item ->
            pendingAddresses[item.threadId] = item.addresses
            pendingTitles[item.threadId] = item.conversation.title
        }
        pendingDeletes.update { ids -> ids + items.map { it.threadId } }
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
     * finish the deletes here once it has, unless they were undone meanwhile.
     */
    fun commitDeleteAfter(threadIds: Collection<Long>, delayMillis: Long) {
        threadIds.forEach { threadId ->
            val job = viewModelScope.launch {
                delay(delayMillis)
                scheduledCommits.remove(threadId)
                commitDelete(listOf(threadId))
            }
            scheduledCommits.put(threadId, job)?.cancel()
        }
    }

    fun undoDelete(threadIds: Collection<Long>) {
        threadIds.forEach { threadId ->
            scheduledCommits.remove(threadId)?.cancel()
            pendingAddresses.remove(threadId)
            pendingTitles.remove(threadId)
        }
        pendingDeletes.update { it - threadIds.toSet() }
    }

    /** Deletes for real, one thread after another. Safe to call twice or after an undo (then it does nothing). */
    fun commitDelete(threadIds: Collection<Long>) {
        val waiting = threadIds.filter { it in pendingDeletes.value }
        threadIds.forEach(pendingTitles::remove)
        if (waiting.isEmpty()) return
        val going = waiting.toSet()
        deleted.update { it + going }
        pendingDeletes.update { it - going }
        commitScope.launch { waiting.forEach { deleteNow(it) } }
    }

    private suspend fun deleteNow(threadId: Long) {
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

    private fun deleteFailed(threadId: Long) {
        deleted.update { it - threadId }
        _deleteFailures.trySend(threadId)
    }

    /** Marks [items] read, or unread; those that are already are left alone. */
    fun markRead(items: List<InboxItem>, read: Boolean) {
        val changing = items.filter { (it.conversation.unreadCount > 0) == read }.map { it.threadId }
        commitScope.launch {
            changing.forEach { threadId ->
                attempt("Read toggle") {
                    if (read) {
                        repository.markThreadRead(threadId)
                        // Read here, so its notification has no reason to stay.
                        withContext(Dispatchers.IO) { onThreadRead(threadId) }
                    } else {
                        repository.markThreadUnread(threadId)
                    }
                }
            }
        }
    }

    /** Every thread read at once, archived and spam included; their notifications go too. */
    fun markAllRead() {
        commitScope.launch {
            attempt("Mark all read") {
                repository.markAllRead()
                onAllRead()
            }
        }
    }

    fun setPinned(item: InboxItem, pinned: Boolean) {
        write("Pin", listOf(item)) { if (pinned) prefs.pin(it.threadId, it.addresses) else prefs.unpin(it.threadId) }
    }

    fun mute(items: List<InboxItem>, duration: MuteDuration) {
        val until = duration.untilMillis(System.currentTimeMillis())
        write("Mute", items) { prefs.mute(it.threadId, it.addresses, until) }
    }

    fun unmute(items: List<InboxItem>) = write("Unmute", items) { prefs.unmute(it.threadId) }

    /** Moves the threads to the archive at once (the list hides them before the store answers). */
    fun archive(items: List<InboxItem>) {
        move(items, from = unarchiving, to = archiving)
        write("Archive", items, onError = { item -> archiving.update { it - item.threadId } }) { prefs.archive(it.threadId, it.addresses) }
    }

    fun unarchive(items: List<InboxItem>) {
        move(items, from = archiving, to = unarchiving)
        write("Unarchive", items, onError = { item -> unarchiving.update { it - item.threadId } }) { prefs.unarchive(it.threadId) }
    }

    /** Undo of [archive]: back to the inbox, and back among the pins if pinned (archiving unpins). */
    fun undoArchive(items: List<InboxItem>) {
        move(items, from = archiving, to = unarchiving)
        write("Undo archive", items, onError = { item -> unarchiving.update { it - item.threadId } }) {
            prefs.unarchive(it.threadId)
            if (it.isPinned) prefs.pin(it.threadId, it.addresses)
        }
    }

    /**
     * The other way wins: a move undone before the store ever reported it would otherwise stay
     * expected, and keep its thread hidden.
     */
    private fun move(items: List<InboxItem>, from: MutableStateFlow<Set<Long>>, to: MutableStateFlow<Set<Long>>) {
        val ids = items.mapTo(HashSet()) { it.threadId }
        from.update { it - ids }
        to.update { it + ids }
    }

    /** Changes to [prefs] one at a time and in order, so an undo never overtakes what it takes back. */
    private val writes = Mutex()

    private fun write(what: String, items: List<InboxItem>, onError: (InboxItem) -> Unit = {}, block: suspend (InboxItem) -> Unit) {
        // Undispatched, so the turn is taken here, in the order of the taps; the work itself runs in the scope.
        commitScope.launch(start = CoroutineStart.UNDISPATCHED) {
            writes.withLock {
                yield()
                items.forEach { item -> attempt(what) { block(item) } ?: onError(item) }
            }
        }
    }

    /** [block]'s result, or null (and a line in the log) when it fails: the next item still gets its turn. */
    private suspend fun <T : Any> attempt(what: String, block: suspend () -> T?): T? = try {
        block()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.e(TAG, "$what failed", e)
        null
    }

    override fun onCleared() {
        // The screen is gone for good: whatever is still waiting on undo goes through.
        commitDelete(pendingDeletes.value)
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
