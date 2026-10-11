package com.essage.app.conversation

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.Telephony
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ConversationHeader(
    val title: String,
    val subtitle: String,
    /** Where replies go. Null until known (a brand-new thread still resolving). */
    val address: String?,
)

class ConversationViewModel(
    private val threadId: Long,
    private val fallbackAddress: String?,
    initialDraft: String?,
    private val telephony: Telephony,
) : ViewModel() {
    private val repository = telephony.repository

    private val _header = MutableStateFlow(
        ConversationHeader(
            title = fallbackAddress.orEmpty(),
            subtitle = fallbackAddress.orEmpty(),
            address = fallbackAddress,
        ),
    )
    val header: StateFlow<ConversationHeader> = _header.asStateFlow()

    private val messages: StateFlow<List<Message>?> = repository.messages(threadId)
        .catch { e ->
            Log.e(TAG, "Could not load thread $threadId", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Newest first, for a reverseLayout list. Null while loading. */
    val entries: StateFlow<List<ConversationEntry>?> = messages
        .map { list ->
            list?.let {
                ConversationEntries.build(it, OtpDetector::detect, OtpDetector.POPUP_THRESHOLD).asReversed()
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var draft by mutableStateOf(initialDraft.orEmpty())
        private set

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val visible = MutableStateFlow(false)

    init {
        viewModelScope.launch { loadHeader() }
        // Anything that arrives while the thread is on screen counts as read.
        viewModelScope.launch {
            combine(messages.filterNotNull(), visible) { list, isVisible ->
                isVisible && list.any { it.direction == Direction.Incoming && !it.read }
            }
                .distinctUntilChanged()
                .collect { hasUnread ->
                    if (hasUnread) {
                        try {
                            repository.markThreadRead(threadId)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            Log.w(TAG, "Mark read failed", e)
                        }
                    }
                }
        }
        // A thread opened from a bare id learns its address from its first message.
        viewModelScope.launch {
            messages.filterNotNull().collect { list ->
                if (_header.value.address == null && list.isNotEmpty()) loadHeader(list.first().address)
            }
        }
    }

    fun setVisible(value: Boolean) {
        visible.value = value
    }

    fun updateDraft(value: String) {
        draft = value
    }

    fun clearError() {
        _error.value = null
    }

    fun send() {
        val body = draft.trim()
        val address = _header.value.address
        if (body.isEmpty() || address == null) return
        draft = ""
        viewModelScope.launch {
            try {
                telephony.sender.send(address, body)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Send failed", e)
                if (draft.isEmpty()) draft = body
                _error.value = "Couldn't send. ${e.message.orEmpty()}".trim()
            }
        }
    }

    /** Re-sends a failed message and drops the failed copy. */
    fun retry(message: Message) {
        viewModelScope.launch {
            try {
                repository.deleteMessage(message.id, message.isMms)
                telephony.sender.send(message.address, message.body, message.subscriptionId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Retry failed", e)
                _error.value = "Couldn't send. ${e.message.orEmpty()}".trim()
            }
        }
    }

    fun delete(message: Message) {
        viewModelScope.launch {
            try {
                repository.deleteMessage(message.id, message.isMms)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Delete failed", e)
            }
        }
    }

    private suspend fun loadHeader(knownAddress: String? = null) {
        try {
            val conversation = repository.conversation(threadId)
            if (conversation != null && conversation.recipients.isNotEmpty()) {
                _header.value = ConversationHeader(
                    title = conversation.title,
                    subtitle = conversation.recipients.joinToString(", ") { it.address },
                    // Group threads reply to the first recipient until group MMS lands (M3).
                    address = conversation.recipients.first().address,
                )
                return
            }
            val address = knownAddress ?: fallbackAddress ?: return
            val recipient = repository.recipient(address)
            _header.value = ConversationHeader(title = recipient.label, subtitle = address, address = address)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not load thread header", e)
        }
    }

    private companion object {
        const val TAG = "Conversation"
    }
}
