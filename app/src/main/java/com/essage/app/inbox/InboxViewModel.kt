package com.essage.app.inbox

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InboxUiState(
    val loading: Boolean = true,
    val filter: InboxFilter = InboxFilter.All,
    val items: List<InboxItem> = emptyList(),
    /** When [items] were built; rows format their times against it. */
    val now: Long = 0L,
)

class InboxViewModel(private val repository: MessagesRepository) : ViewModel() {
    private val filter = MutableStateFlow(InboxFilter.All)

    private val classified = repository.conversations()
        .map { list ->
            list.map { InboxClassifier.classify(it, OtpDetector::detect, OtpDetector.POPUP_THRESHOLD) }
        }
        .flowOn(Dispatchers.Default)
        .catch { e ->
            Log.e("Inbox", "Could not load conversations", e)
            emit(emptyList())
        }

    val state: StateFlow<InboxUiState> = combine(classified, filter) { items, f ->
        InboxUiState(
            loading = false,
            filter = f,
            items = InboxClassifier.filter(items, f),
            now = System.currentTimeMillis(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    fun setFilter(value: InboxFilter) {
        filter.value = value
    }

    fun deleteThread(threadId: Long) {
        viewModelScope.launch {
            try {
                repository.deleteThread(threadId)
            } catch (e: Exception) {
                Log.e("Inbox", "Delete failed", e)
            }
        }
    }
}
