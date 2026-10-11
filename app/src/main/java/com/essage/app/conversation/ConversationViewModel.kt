package com.essage.app.conversation

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.util.Addresses
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.AttachmentTooLargeException
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.OutgoingAttachment
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.SimCard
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
import kotlinx.coroutines.withContext

data class ConversationHeader(
    val title: String,
    val subtitle: String,
    /** Where replies go: one address, or everyone in a group. Empty until known. */
    val addresses: List<String>,
    /** Contact details for [addresses], used to name senders in a group. */
    val recipients: List<Recipient> = emptyList(),
) {
    /** Replies go out as one MMS to everyone. */
    val isGroup: Boolean get() = addresses.size > 1
}

class ConversationViewModel(
    private val threadId: Long,
    private val fallbackAddresses: List<String>,
    /** The title the previous screen showed, used until the thread's own header loads. */
    titleHint: String?,
    initialDraft: String?,
    initialAttachments: List<OutgoingAttachment>,
    private val telephony: Telephony,
    private val preferredSubscriptionId: () -> Int,
) : ViewModel() {
    private val repository = telephony.repository

    private val _header = MutableStateFlow(
        ConversationHeader(
            title = titleHint ?: fallbackAddresses.joinToString(", "),
            subtitle = fallbackAddresses.joinToString(", "),
            addresses = fallbackAddresses,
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
    val entries: StateFlow<List<ConversationEntry>?> = combine(messages, _header) { list, header -> list to header }
        .distinctUntilChanged { old, new ->
            old.first === new.first && old.second.isGroup == new.second.isGroup &&
                old.second.recipients == new.second.recipients
        }
        .map { (list, header) ->
            list?.let {
                val labels = if (header.isGroup) senderLabels(header.recipients) else null
                ConversationEntries.build(
                    messages = it,
                    detect = OtpDetector::detect,
                    threshold = OtpDetector.POPUP_THRESHOLD,
                    senderLabel = labels,
                ).asReversed()
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _sims = MutableStateFlow<List<SimCard>>(emptyList())

    /** Active SIMs; the SIM picker and markers only show with two or more. */
    val sims: StateFlow<List<SimCard>> = _sims.asStateFlow()

    /** A SIM the user picked in the composer; null follows [SimChoice.pick]. */
    private val chosenSim = MutableStateFlow<Int?>(null)

    /** The subscription the next message goes out on (-1: system default). */
    val subscriptionId: StateFlow<Int> = combine(_sims, messages, chosenSim) { sims, list, chosen ->
        chosen?.takeIf { id -> sims.any { it.subscriptionId == id } }
            ?: SimChoice.pick(sims, list.orEmpty(), preferredSubscriptionId(), telephony.sims.defaultSmsSubscriptionId())
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), -1)

    var draft by mutableStateOf(initialDraft.orEmpty())
        private set

    /** Pictures and videos waiting in the composer. */
    var attachments by mutableStateOf(initialAttachments.take(MAX_ATTACHMENTS))
        private set

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val visible = MutableStateFlow(false)

    init {
        viewModelScope.launch { loadHeader() }
        viewModelScope.launch { refreshSims() }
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
                if (_header.value.addresses.isEmpty() && list.isNotEmpty()) loadHeader(listOf(list.first().address))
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

    fun showError(message: String) {
        _error.value = message
    }

    /** Re-reads the SIM list, e.g. after the phone permission was granted. */
    fun refreshSims() {
        viewModelScope.launch {
            _sims.value = try {
                withContext(Dispatchers.IO) { telephony.sims.active() }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not list SIMs", e)
                emptyList()
            }
        }
    }

    fun chooseSim(subscriptionId: Int) {
        chosenSim.value = subscriptionId
    }

    fun addAttachments(picked: List<OutgoingAttachment>) {
        val merged = (attachments + picked).distinctBy { it.uri }
        if (merged.size > MAX_ATTACHMENTS) _error.value = "Up to $MAX_ATTACHMENTS attachments per message"
        attachments = merged.take(MAX_ATTACHMENTS)
    }

    fun removeAttachment(attachment: OutgoingAttachment) {
        attachments = attachments - attachment
    }

    /** Texts go out as SMS; anything with attachments, or to a group, as MMS. */
    val sendsAsMms: Boolean get() = attachments.isNotEmpty() || _header.value.isGroup

    fun send() {
        val body = draft.trim()
        val media = attachments
        val addresses = _header.value.addresses
        if ((body.isEmpty() && media.isEmpty()) || addresses.isEmpty()) return
        val subscription = subscriptionId.value
        val mms = sendsAsMms
        draft = ""
        attachments = emptyList()
        viewModelScope.launch {
            try {
                if (mms) {
                    telephony.mms.send(addresses, body, media, subscription)
                } else {
                    telephony.sender.send(addresses.first(), body, subscription)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Send failed", e)
                // Give the message back so nothing typed or picked is lost.
                if (draft.isEmpty()) draft = body
                if (attachments.isEmpty()) attachments = media
                _error.value = sendError(e)
            }
        }
    }

    /** Re-sends a failed message and drops the failed copy. */
    fun retry(message: Message) {
        viewModelScope.launch {
            try {
                if (message.isMms) {
                    // Send first: the new MMS reads its media from the failed copy's parts.
                    val media = message.attachments.map { OutgoingAttachment(it.uri.toUri(), it.contentType, it.name) }
                    val addresses = _header.value.addresses.ifEmpty { listOf(message.address) }
                    telephony.mms.send(addresses, message.body, media, message.subscriptionId)
                    repository.deleteMessage(message.id, isMms = true)
                } else {
                    repository.deleteMessage(message.id, isMms = false)
                    telephony.sender.send(message.address, message.body, message.subscriptionId)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Retry failed", e)
                _error.value = sendError(e)
            }
        }
    }

    /** Fetches an MMS that is still waiting on the carrier's server. */
    fun download(message: Message) {
        viewModelScope.launch {
            try {
                telephony.mms.download(message.id)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Download failed", e)
                _error.value = "Couldn't download. ${e.message.orEmpty()}".trim()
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

    private suspend fun loadHeader(knownAddresses: List<String>? = null) {
        try {
            val conversation = repository.conversation(threadId)
            if (conversation != null && conversation.recipients.isNotEmpty()) {
                _header.value = ConversationHeader(
                    title = conversation.title,
                    subtitle = conversation.recipients.joinToString(", ") { it.address },
                    addresses = conversation.recipients.map { it.address },
                    recipients = conversation.recipients,
                )
                return
            }
            val addresses = knownAddresses ?: fallbackAddresses.takeIf { it.isNotEmpty() } ?: return
            val recipients = addresses.map { repository.recipient(it) }
            _header.value = ConversationHeader(
                title = recipients.joinToString(", ") { it.label },
                subtitle = addresses.joinToString(", "),
                addresses = addresses,
                recipients = recipients,
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not load thread header", e)
        }
    }

    private fun sendError(e: Exception): String =
        if (e is AttachmentTooLargeException) {
            e.message ?: "Attachment too large"
        } else {
            "Couldn't send. ${e.message.orEmpty()}".trim()
        }

    companion object {
        /** What the composer accepts per message; carriers cap the total size anyway. */
        const val MAX_ATTACHMENTS = 5
        private const val TAG = "Conversation"

        /** Names a group sender from the thread's recipients, falling back to the raw address. */
        fun senderLabels(recipients: List<Recipient>): (String) -> String = { address ->
            recipients.firstOrNull { Addresses.same(it.address, address) }?.label ?: address
        }
    }
}
