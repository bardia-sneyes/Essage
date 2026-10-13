package com.essage.app.details

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.conversation.ConversationEntries
import com.essage.app.conversation.ConversationHeader
import com.essage.app.conversation.ConversationViewModel
import com.essage.app.conversation.MuteDuration
import com.essage.app.util.Addresses
import com.essage.app.util.Links
import com.essage.core.data.Blocking
import com.essage.core.data.ConversationFlags
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.Drafts
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A picture, video or file sent in the thread, newest first. */
data class SharedPart(val attachment: Attachment, val dateMillis: Long, val messageKey: String)

/** A web link written in the thread, newest first, each address once. */
data class SharedLink(val url: String, val host: String, val dateMillis: Long, val messageKey: String)

/** What the thread holds besides its people: its media, files and links. */
data class ThreadContent(
    val media: List<SharedPart> = emptyList(),
    val files: List<SharedPart> = emptyList(),
    val links: List<SharedLink> = emptyList(),
    val messageCount: Int = 0,
    /** The oldest message, for "since March 2024". */
    val firstMillis: Long? = null,
) {
    companion object {
        /** Pure, so the sorting rules can be tested. [messages] oldest first, as the provider gives them. */
        fun of(messages: List<Message>): ThreadContent {
            val media = ArrayList<SharedPart>()
            val files = ArrayList<SharedPart>()
            val links = LinkedHashMap<String, SharedLink>()
            for (message in messages.asReversed()) {
                val key = ConversationEntries.keyOf(message)
                for (attachment in message.attachments) {
                    val part = SharedPart(attachment, message.dateMillis, key)
                    if (attachment.isImage || attachment.isVideo) media += part else files += part
                }
                for (found in Links.find(message.body)) {
                    val normalized = found.url.trimEnd('/')
                    if (normalized !in links) links[normalized] = SharedLink(found.url, Links.host(found.url), message.dateMillis, key)
                }
            }
            return ThreadContent(media, files, links.values.toList(), messages.size, messages.firstOrNull()?.dateMillis)
        }
    }
}

/** The thread's people and the user's choices for it. */
data class DetailsHeader(
    val title: String,
    /** The members' names, whatever the thread is called. */
    val membersTitle: String,
    val name: String?,
    val recipients: List<Recipient>,
    val addresses: List<String>,
) {
    val isGroup: Boolean get() = addresses.size > 1
}

data class DetailsState(
    val header: DetailsHeader,
    val flags: ConversationFlags? = null,
    val blocked: Boolean = false,
    val spam: Boolean = false,
    /** Null until the thread has been read. */
    val content: ThreadContent? = null,
) {
    val pinned: Boolean get() = flags?.isPinned == true
    val archived: Boolean get() = flags?.isArchived == true
    val mutedUntil: Long? get() = flags?.mutedUntilMillis?.takeIf { it > System.currentTimeMillis() }
}

/**
 * The conversation details screen: who is in the thread, what was shared in it, and every
 * per-thread choice (name, pin, archive, mute, block, spam, delete) in one place.
 */
class ConversationDetailsViewModel(
    private val threadId: Long,
    titleHint: String?,
    private val repository: MessagesRepository,
    private val prefs: ConversationPrefs,
    private val blocking: Blocking,
    private val spamLists: SpamLists,
    private val drafts: Drafts?,
    private val onThreadDeleted: (Long) -> Unit,
) : ViewModel() {

    private val header = MutableStateFlow(DetailsHeader(titleHint.orEmpty(), titleHint.orEmpty(), null, emptyList(), emptyList()))

    private val messages: StateFlow<List<Message>?> = repository.messages(threadId)
        .catch { e ->
            Log.e(TAG, "Could not read thread $threadId", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val content = messages.map { list -> list?.let(ThreadContent::of) }.flowOn(Dispatchers.Default)

    private val flags = prefs.flags().map { it[threadId] }.catch { e ->
        Log.w(TAG, "Could not read the conversation flags", e)
        emit(null)
    }

    private val blocked = combine(blocking.blocked(), header) { list, h ->
        val address = h.addresses.singleOrNull()
        address != null && list.any { Addresses.same(it, address) }
    }.catch { emit(false) }

    private val spam = combine(messages, header, spamLists.changes()) { list, h, lists ->
        val input = ConversationViewModel.spamInput(list.orEmpty(), ConversationHeader(h.title, "", h.addresses, h.recipients))
        input != null && lists.filter.categorize(input, Intelligence.engine.categorizer.withoutSpamLists()).category == MessageCategory.Spam
    }.catch { emit(false) }.flowOn(Dispatchers.Default)

    val state: StateFlow<DetailsState> = combine(header, flags, blocked, spam, content) { h, f, b, s, c ->
        val named = f?.name
        DetailsState(
            header = h.copy(title = named ?: h.membersTitle.ifEmpty { h.title }, name = named),
            flags = f,
            blocked = b,
            spam = s,
            content = c,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailsState(header.value))

    private val _notice = MutableStateFlow<String?>(null)

    /** A short confirmation or error for the snackbar. */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun clearNotice() {
        _notice.value = null
    }

    init {
        viewModelScope.launch {
            try {
                val conversation = repository.conversation(threadId) ?: return@launch
                header.value = DetailsHeader(
                    title = conversation.title,
                    membersTitle = conversation.membersTitle,
                    name = null,
                    recipients = conversation.recipients,
                    addresses = conversation.recipients.map { it.address },
                )
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not read the thread header", e)
            }
        }
    }

    private val addresses: List<String> get() = header.value.addresses

    fun rename(name: String?) = write("Rename") {
        prefs.rename(threadId, addresses, name)
        _notice.value = if (name.isNullOrBlank()) "Name removed" else "Renamed to ${name.trim()}"
    }

    fun togglePin() {
        val pinned = state.value.pinned
        write("Pin") {
            if (pinned) prefs.unpin(threadId) else prefs.pin(threadId, addresses)
            _notice.value = if (pinned) "Unpinned" else "Pinned to the top of the inbox"
        }
    }

    fun toggleArchive() {
        val archived = state.value.archived
        write("Archive") {
            if (archived) prefs.unarchive(threadId) else prefs.archive(threadId, addresses)
            _notice.value = if (archived) "Moved to the inbox" else "Archived"
        }
    }

    fun mute(duration: MuteDuration) = write("Mute") {
        prefs.mute(threadId, addresses, duration.untilMillis(System.currentTimeMillis()))
    }

    fun unmute() = write("Unmute") { prefs.unmute(threadId) }

    fun block(deleteThread: Boolean, onDeleted: () -> Unit) {
        val address = addresses.singleOrNull() ?: return
        write("Block") {
            if (!blocking.block(address)) {
                _notice.value = "Couldn't block $address"
                return@write
            }
            if (deleteThread) {
                delete()
                onDeleted()
            } else {
                _notice.value = "Blocked $address"
            }
        }
    }

    fun unblock() {
        val address = addresses.singleOrNull() ?: return
        write("Unblock") {
            blocking.unblock(address)
            _notice.value = "Unblocked $address"
        }
    }

    fun toggleSpam() {
        val address = addresses.singleOrNull() ?: return
        val wasSpam = state.value.spam
        write(if (wasSpam) "Not spam" else "Report spam") {
            if (wasSpam) spamLists.markNotSpam(address) else spamLists.reportSpam(address)
            _notice.value = if (wasSpam) "Marked as not spam" else "Reported as spam"
        }
    }

    /** Deletes the whole conversation, then [onDeleted] (to leave the screen). */
    fun deleteThread(onDeleted: () -> Unit) = write("Delete") {
        delete()
        onDeleted()
    }

    private suspend fun delete() {
        val people = addresses
        repository.deleteThread(threadId)
        prefs.forget(threadId)
        drafts?.clear(threadId, people)
        onThreadDeleted(threadId)
    }

    private fun write(what: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "$what failed", e)
                _notice.value = "$what failed"
            }
        }
    }

    private companion object {
        const val TAG = "ConversationDetails"
    }
}
