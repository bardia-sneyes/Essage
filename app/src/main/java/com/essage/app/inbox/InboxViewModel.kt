package com.essage.app.inbox

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.data.ConversationItem
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.OtpRuleSet
import com.essage.core.data.OtpSenderRules
import com.essage.core.data.Draft
import com.essage.core.data.Drafts
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    /** When the lists were built; rows format their times against it. */
    val now: Long = 0L,
)

private data class Classified(val pinned: List<InboxItem>, val inbox: List<InboxItem>, val archived: List<InboxItem>)

/**
 * Inbox and archive. Pins, archive and mutes come from core:data's [ConversationPrefs]; each
 * thread is put into a smart section by [InboxClassifier] off the main thread.
 *
 * @param commitScope outlives the screen, so a delete whose undo window closed still finishes
 * when the user has already moved on (the application scope).
 */
class InboxViewModel(
    private val repository: MessagesRepository,
    private val prefs: ConversationPrefs,
    private val spam: SpamLists,
    /** What the user said about each sender's codes; null applies no rules. */
    private val otpRules: OtpSenderRules? = null,
    /** "Hide codes from the main inbox": keeps code threads out of All (they stay under Codes). */
    private val hideCodes: Flow<Boolean> = flowOf(false),
    private val commitScope: CoroutineScope,
    private val onThreadDeleted: (Long) -> Unit = {},
    /** Unsent drafts, shown on their rows; null shows none. */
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

    private val cache = ClassificationCache()

    /** A new filter (any list edit) re-classifies every thread at once. */
    private val spamFilter = spam.changes()
        .map { it.filter }
        .catch { e ->
            Log.w(TAG, "Could not read the spam lists", e)
            emit(SpamFilter.EMPTY)
        }

    private val codeRules = (otpRules?.changes() ?: flowOf(OtpRuleSet.EMPTY))
        .catch { e ->
            Log.w(TAG, "Could not read the code rules", e)
            emit(OtpRuleSet.EMPTY)
        }

    /** Everything a classification depends on besides the thread itself; one instance per change. */
    private class Rules(val spam: SpamFilter, val codes: OtpRuleSet)

    private val rules = combine(spamFilter, codeRules, ::Rules)

    private val classified = combine(prefs.organize(repository.conversations()), rules, ::Pair)
        .onEach { (organized, _) ->
            cache.retain(organized.pinned.ids() + organized.inbox.ids() + organized.archived.ids())
        }
        .map { (organized, rules) ->
            Classified(
                pinned = organized.pinned.map { toItem(it, rules) },
                inbox = organized.inbox.map { toItem(it, rules) },
                archived = organized.archived.map { toItem(it, rules) },
            )
        }
        .flowOn(Dispatchers.Default)
        .catch { e ->
            Log.e(TAG, "Could not load conversations", e)
            emit(Classified(emptyList(), emptyList(), emptyList()))
        }

    /** Contact names of draft recipients, for rows of drafts to numbers never texted. */
    private val draftLabels = HashMap<String, Recipient>()

    private val draftList = (drafts?.changes() ?: flowOf(emptyList()))
        .map { list ->
            list.flatMap { it.addresses }.distinct().forEach { address ->
                if (address !in draftLabels) {
                    draftLabels[address] = try {
                        repository.recipient(address)
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        Recipient(address, null, null)
                    }
                }
            }
            list
        }
        .catch { e ->
            Log.w(TAG, "Could not read drafts", e)
            emit(emptyList<Draft>())
        }

    private val withDrafts = combine(classified, draftList) { lists, list ->
        val listed = lists.pinned + lists.inbox + lists.archived
        val orphans = InboxDrafts.orphans(list, listed) { draftLabels[it] ?: Recipient(it, null, null) }
        Classified(
            pinned = InboxDrafts.attach(lists.pinned, list, resort = false),
            inbox = InboxDrafts.attach(lists.inbox + orphans, list, resort = true),
            archived = InboxDrafts.attach(lists.archived, list, resort = false),
        )
    }

    private val hidden = combine(pendingDeletes, deleted, archiving, unarchiving) { pending, gone, toArchive, fromArchive ->
        Hidden(pending + gone, toArchive, fromArchive)
    }

    val state: StateFlow<InboxUiState> = combine(combine(withDrafts, hideCodes.distinctUntilChanged(), ::Pair), selectedFilter, hidden) { (lists, hideOtp), selected, hide ->
        forgetSettled(lists)
        val pinned = lists.pinned.filter { it.threadId !in hide.everywhere && it.threadId !in hide.fromInbox }
        val inbox = lists.inbox.filter { it.threadId !in hide.everywhere && it.threadId !in hide.fromInbox }
        val archived = lists.archived.filter { it.threadId !in hide.everywhere && it.threadId !in hide.fromArchive }
        val filters = InboxClassifier.available(pinned + inbox)
        val filter = InboxClassifier.effective(selected, filters)
        InboxUiState(
            loading = false,
            filter = filter,
            filters = filters,
            pinned = InboxClassifier.filter(pinned, filter, hideOtp),
            items = InboxClassifier.filter(inbox, filter, hideOtp),
            archived = archived,
            now = System.currentTimeMillis(),
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InboxUiState())

    /**
     * Drops optimistic entries once the lists they hide things from agree with them: deletions
     * the provider no longer lists, moves that have landed. Judged against the same lists this
     * state is built from, so a hidden thread never flashes back for a frame. A change here
     * re-runs the state with identical lists, which then finds nothing more to drop.
     */
    private fun forgetSettled(lists: Classified) {
        val archivedIds = lists.archived.mapTo(HashSet()) { it.threadId }
        val present = HashSet<Long>(archivedIds).apply {
            lists.pinned.mapTo(this) { it.threadId }
            lists.inbox.mapTo(this) { it.threadId }
        }
        deleted.update { ids -> ids.filterTo(HashSet()) { it in present } }
        archiving.update { ids -> ids.filterTo(HashSet()) { it in present && it !in archivedIds } }
        unarchiving.update { ids -> ids.filterTo(HashSet()) { it in archivedIds } }
    }

    private fun List<ConversationItem>.ids(): Set<Long> = mapTo(HashSet()) { it.threadId }

    private suspend fun toItem(entry: ConversationItem, rules: Rules): InboxItem {
        val filter = rules.spam
        val classification = cache.peek(entry.conversation, rules) ?: run {
            val conversation = entry.conversation
            // Only a thread with a new message (or new rules) reads its last few texts.
            val sample = try {
                repository.threadSample(conversation.threadId, InboxClassifier.RECENT)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                null
            }
            InboxClassifier.classify(
                conversation = conversation,
                recent = sample,
                detect = { body, sender -> OtpDetector.detect(body, sender, rules.codes.ruleFor(sender)) },
                threshold = OtpDetector.POPUP_THRESHOLD,
                // The filter this pass is keyed by, around the installed rules.
                categorize = { input -> filter.categorize(input, Intelligence.engine.categorizer.withoutSpamLists()).category },
                spam = filter,
            ).also { cache.put(conversation, rules, it) }
        }
        return InboxItem(
            conversation = entry.conversation,
            code = classification.code,
            category = classification.category,
            isPinned = entry.isPinned,
            isMuted = entry.isMuted,
        )
    }

    /** "Report spam": the sender goes on the spam numbers list; the inbox re-sorts on its own. */
    fun reportSpam(item: InboxItem) {
        val address = item.addresses.singleOrNull() ?: return
        write("Report spam") { spam.reportSpam(address) }
    }

    /** "Not spam": the sender goes on the allow list and off the spam numbers list. */
    fun markNotSpam(item: InboxItem) {
        val address = item.addresses.singleOrNull() ?: return
        write("Not spam") { spam.markNotSpam(address) }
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

    /** [requestDelete] that also forgets the thread's draft when the delete goes through. */
    fun requestDelete(item: InboxItem) {
        pendingAddresses[item.threadId] = item.addresses
        requestDelete(item.threadId)
    }

    fun undoDelete(threadId: Long) {
        pendingAddresses.remove(threadId)
        pendingDeletes.update { it - threadId }
    }

    /** Deletes for real. Safe to call twice or after an undo (then it does nothing). */
    fun commitDelete(threadId: Long) {
        if (threadId !in pendingDeletes.value) return
        deleted.update { it + threadId }
        pendingDeletes.update { it - threadId }
        commitScope.launch {
            try {
                val addresses = (pendingAddresses.remove(threadId)).orEmpty()
                repository.deleteThread(threadId)
                prefs.forget(threadId)
                drafts?.clear(threadId, addresses)
                onThreadDeleted(threadId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Delete failed", e)
                deleted.update { it - threadId }
            }
        }
    }

    /** Read <-> unread. */
    fun toggleRead(item: InboxItem) {
        val threadId = item.threadId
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

    private data class Hidden(val everywhere: Set<Long>, val fromInbox: Set<Long>, val fromArchive: Set<Long>)

    private companion object {
        const val TAG = "Inbox"
    }
}
