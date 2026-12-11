package com.essage.app.details

import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.R
import com.essage.app.conversation.ConversationEntries
import com.essage.app.conversation.ConversationHeader
import com.essage.app.conversation.ConversationViewModel
import com.essage.app.conversation.MuteDuration
import com.essage.app.inbox.judgeThread
import com.essage.app.ui.UndoNotice
import com.essage.app.ui.UndoNotices
import com.essage.app.util.Addresses
import com.essage.app.util.AppText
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
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

/**
 * Holds back a first emission that may be only the newest window of a long thread (the repository
 * emits that window before the full history), so the counts and shared media don't show a partial
 * thread and then jump. The full list normally follows at once and replaces the held one; if none
 * does within [patience] (the quick look failed or the thread really is that long), it is shown.
 */
internal fun Flow<List<Message>>.withoutPartialWindow(window: Int = PARTIAL_WINDOW, patience: Long = PARTIAL_PATIENCE_MILLIS): Flow<List<Message>> {
    val source = this
    return flow {
        var first = true
        emitAll(
            source.transformLatest { list ->
                if (first && list.size >= window) delay(patience)
                first = false
                emit(list)
            },
        )
    }
}

/** The repository's quick first look at a long thread (ProviderMessagesRepository.FIRST_WINDOW). */
private const val PARTIAL_WINDOW = 60
private const val PARTIAL_PATIENCE_MILLIS = 3_000L

/** The thread's people and the user's choices for it. */
data class DetailsHeader(
    val title: String,
    /** The members' names, whatever the thread is called. */
    val membersTitle: String,
    val name: String?,
    val recipients: List<Recipient>,
    val addresses: List<String>,
    /** The listed business this conversation is with; never for a group. */
    val brand: Brand? = recipients.singleOrNull()?.brand,
    /** The business it would be shown as, had "show the number" not been chosen for it. */
    val hiddenBrand: Brand? = null,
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
    brandHint: Brand? = null,
    /** The business an address is listed as while its number is shown instead. */
    private val hiddenBrand: suspend (address: String) -> Brand? = { null },
    private val setBrandHidden: suspend (address: String, hide: Boolean) -> Unit = { _, _ -> },
) : ViewModel() {

    private val header = MutableStateFlow(DetailsHeader(titleHint.orEmpty(), titleHint.orEmpty(), null, emptyList(), emptyList(), brandHint))

    private val messages: StateFlow<List<Message>?> = repository.messages(threadId)
        .withoutPartialWindow()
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

    /** What was just done and can still be undone: spam, unblocking. */
    val undoNotices = UndoNotices()

    override fun onCleared() = undoNotices.close()

    fun clearNotice() {
        _notice.value = null
    }

    init {
        viewModelScope.launch { loadHeader() }
        // Saving the number as a contact from here shows the new name when you come back.
        viewModelScope.launch {
            repository.contactsChanges()
                .catch { e -> Log.w(TAG, "Could not watch contacts", e) }
                .collect { loadHeader() }
        }
    }

    private suspend fun loadHeader() {
        try {
            val conversation = repository.conversation(threadId) ?: return
            header.value = DetailsHeader(
                title = conversation.title,
                membersTitle = conversation.membersTitle,
                name = null,
                recipients = conversation.recipients,
                addresses = conversation.recipients.map { it.address },
                hiddenBrand = conversation.recipients.singleOrNull()
                    ?.takeIf { it.displayName == null && it.brand == null }
                    ?.let { hiddenBrand(it.address) },
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read the thread header", e)
        }
    }

    private val addresses: List<String> get() = header.value.addresses

    fun rename(name: String?) = write("Rename", R.string.media_details_rename_failed) {
        prefs.rename(threadId, addresses, name)
        _notice.value = if (name.isNullOrBlank()) AppText.get(R.string.media_details_name_removed) else AppText.get(R.string.media_details_renamed, name.trim())
    }

    /** Between the business's name and logo and the plain number; the header follows by itself. */
    fun showBrand(show: Boolean) {
        val address = addresses.singleOrNull() ?: return
        write("Show brand", R.string.brands_change_failed) { setBrandHidden(address, !show) }
    }

    fun togglePin() {
        val pinned = state.value.pinned
        write("Pin", R.string.media_details_pin_failed) {
            if (pinned) prefs.unpin(threadId) else prefs.pin(threadId, addresses)
            _notice.value = AppText.get(if (pinned) R.string.media_details_unpinned else R.string.media_details_pinned)
        }
    }

    fun toggleArchive() {
        val archived = state.value.archived
        write("Archive", R.string.media_details_archive_failed) {
            if (archived) prefs.unarchive(threadId) else prefs.archive(threadId, addresses)
            _notice.value = AppText.get(if (archived) R.string.media_details_unarchived else R.string.media_details_archived)
        }
    }

    fun mute(duration: MuteDuration) = write("Mute", R.string.media_details_mute_failed) {
        prefs.mute(threadId, addresses, duration.untilMillis(System.currentTimeMillis()))
    }

    fun unmute() = write("Unmute", R.string.media_details_unmute_failed) { prefs.unmute(threadId) }

    fun block(deleteThread: Boolean, onDeleted: () -> Unit) {
        val address = addresses.singleOrNull() ?: return
        write("Block", R.string.media_details_block_failed) {
            // Leaving the screen between the block and the delete must not strand a blocked, undeleted thread.
            val gone = withContext(NonCancellable) {
                if (!blocking.block(address)) {
                    _notice.value = AppText.get(R.string.media_details_block_error, address)
                    return@withContext false
                }
                if (!deleteThread) {
                    _notice.value = AppText.get(R.string.media_details_blocked, address)
                    return@withContext false
                }
                delete()
            }
            if (gone) onDeleted()
        }
    }

    fun unblock() {
        val address = addresses.singleOrNull() ?: return
        write("Unblock", R.string.media_details_unblock_failed) {
            blocking.unblock(address)
            undoNotices.offer(
                UndoNotice(AppText.get(R.string.media_details_unblocked, address)) {
                    write("Block again", R.string.media_details_block_failed) {
                        if (!blocking.block(address)) _notice.value = AppText.get(R.string.media_details_block_error, address)
                    }
                },
            )
        }
    }

    fun toggleSpam() {
        val address = addresses.singleOrNull() ?: return
        val wasSpam = state.value.spam
        write(
            if (wasSpam) "Not spam" else "Report spam",
            if (wasSpam) R.string.media_details_not_spam_failed else R.string.media_details_report_spam_failed,
        ) {
            val mark = spamLists.judgeThread(repository, threadId, address, spam = !wasSpam)
            undoNotices.offer(
                UndoNotice(AppText.get(if (wasSpam) R.string.media_details_marked_not_spam else R.string.media_details_reported_spam)) {
                    write("Undo spam", if (wasSpam) R.string.media_details_report_spam_failed else R.string.media_details_not_spam_failed) { spamLists.undo(mark) }
                },
            )
        }
    }

    /** Deletes the whole conversation, then [onDeleted] (to leave the screen). */
    fun deleteThread(onDeleted: () -> Unit) = write("Delete", R.string.media_details_delete_failed) {
        if (withContext(NonCancellable) { delete() }) onDeleted()
    }

    /** True when the provider removed the thread; otherwise nothing else is touched and the failure notice shows. */
    private suspend fun delete(): Boolean {
        val people = addresses
        if (!repository.deleteThread(threadId)) {
            _notice.value = AppText.get(R.string.media_details_delete_failed)
            return false
        }
        prefs.forget(threadId)
        drafts?.clear(threadId, people)
        onThreadDeleted(threadId)
        return true
    }

    /** Runs [block]; [what] names it in the log, [failed] is the notice when it throws. */
    private fun write(what: String, @StringRes failed: Int, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "$what failed", e)
                _notice.value = AppText.get(failed)
            }
        }
    }

    private companion object {
        const val TAG = "ConversationDetails"
    }
}
