package com.essage.app.inbox

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InboxUiState(
    val loading: Boolean = true,
    val filter: InboxFilter = InboxFilter.All,
    val items: List<InboxItem> = emptyList(),
    /** When [items] were built; rows format their times against it. */
    val now: Long = 0L,
)

/**
 * @param commitScope outlives the screen, so a delete whose undo window closed still finishes
 * when the user has already moved on (the application scope).
 */
class InboxViewModel(
    private val repository: MessagesRepository,
    private val commitScope: CoroutineScope,
    private val onThreadDeleted: (Long) -> Unit = {},
) : ViewModel() {
    private val filter = MutableStateFlow(InboxFilter.All)

    /** Swiped away, undo still possible: hidden but not deleted yet. */
    private val pendingDeletes = MutableStateFlow<Set<Long>>(emptySet())

    /** Deleted, but the provider may not have reported it yet: kept hidden to avoid a flash. */
    private val deleted = MutableStateFlow<Set<Long>>(emptySet())

    private val classified = repository.conversations()
        .onEach { list ->
            // Forget deletions once the provider no longer lists them.
            val present = list.mapTo(HashSet()) { it.threadId }
            deleted.update { ids -> ids.filterTo(HashSet()) { it in present } }
        }
        .map { list ->
            list.map { InboxClassifier.classify(it, OtpDetector::detect, OtpDetector.POPUP_THRESHOLD) }
        }
        .flowOn(Dispatchers.Default)
        .catch { e ->
            Log.e(TAG, "Could not load conversations", e)
            emit(emptyList())
        }

    val state: StateFlow<InboxUiState> = combine(classified, filter, pendingDeletes, deleted) { items, f, pending, gone ->
        val visible = if (pending.isEmpty() && gone.isEmpty()) {
            items
        } else {
            items.filter { it.conversation.threadId !in pending && it.conversation.threadId !in gone }
        }
        InboxUiState(
            loading = false,
            filter = f,
            items = InboxClassifier.filter(visible, f),
            now = System.currentTimeMillis(),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    fun setFilter(value: InboxFilter) {
        filter.value = value
    }

    /** Hides the thread at once; [commitDelete] or [undoDelete] decides its fate. */
    fun requestDelete(threadId: Long) {
        pendingDeletes.update { it + threadId }
    }

    fun undoDelete(threadId: Long) {
        pendingDeletes.update { it - threadId }
    }

    /** Deletes for real. Safe to call twice or after an undo (then it does nothing). */
    fun commitDelete(threadId: Long) {
        if (threadId !in pendingDeletes.value) return
        deleted.update { it + threadId }
        pendingDeletes.update { it - threadId }
        commitScope.launch {
            try {
                repository.deleteThread(threadId)
                onThreadDeleted(threadId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Delete failed", e)
                deleted.update { it - threadId }
            }
        }
    }

    /** Read <-> unread, the inbox swipe. */
    fun toggleRead(item: InboxItem) {
        val threadId = item.conversation.threadId
        val unread = item.conversation.unreadCount > 0
        viewModelScope.launch {
            try {
                if (unread) repository.markThreadRead(threadId) else repository.markThreadUnread(threadId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Read toggle failed", e)
            }
        }
    }

    override fun onCleared() {
        // The screen is gone for good: whatever is still waiting on undo goes through.
        pendingDeletes.value.forEach(::commitDelete)
    }

    private companion object {
        const val TAG = "Inbox"
    }
}
