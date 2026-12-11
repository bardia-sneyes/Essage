package com.essage.app.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.conversation.ConversationEntries
import com.essage.app.inbox.InboxClassifier
import com.essage.app.util.Addresses
import com.essage.core.data.ConversationPrefs
import com.essage.core.data.SpamLists
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SpamFilter
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.ThreadSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest

data class SearchUiState(
    val query: String = "",
    /** A message search for the current query is running. */
    val searching: Boolean = false,
    /** Threads whose name or number matches. */
    val people: List<Conversation> = emptyList(),
    /** Message hits, grouped by thread. */
    val groups: List<SearchGroup> = emptyList(),
    /** The query the message results belong to; differs from [query] while typing. */
    val resultsFor: String = "",
    /**
     * Message hits ([com.essage.app.conversation.ConversationEntries.keyOf]) that "Hide each
     * message" hides: their text is not shown, here as in the inbox.
     */
    val hiddenHits: Set<String> = emptySet(),
) {
    val hitCount: Int get() = groups.sumOf { it.hits.size }
}

private data class BodyResults(
    val query: String,
    val groups: List<SearchGroup>?,
    val searching: Boolean,
    /** A look into the hit threads, for the ad filter's sender history; empty when it isn't on. */
    val samples: Map<Long, ThreadSample> = emptyMap(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val repository: MessagesRepository,
    /** For the names the user gave groups; without it threads are known by their members only. */
    private val prefs: ConversationPrefs? = null,
    /** The spam lists, for hiding the texts "Hide each message" hides; null hides none. */
    private val spam: SpamLists? = null,
) : ViewModel() {
    private val query = MutableStateFlow("")

    // Through the prefs so a renamed group is found, and shown, by its own name.
    private val conversations = (
        prefs?.organize(repository.conversations())
            // Newest first again: the organized lists put pinned threads ahead of the rest.
            ?.map { organized ->
                (organized.pinned + organized.inbox + organized.archived)
                    .map { it.conversation }
                    .sortedByDescending { it.dateMillis }
            }
            ?: repository.conversations()
        )
        .catch { e ->
            Log.e(TAG, "Could not load conversations", e)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val people = combine(query, conversations) { q, list -> SearchText.matchConversations(list, q) }
        .flowOn(Dispatchers.Default)

    // Debounced so typing doesn't fire a provider query per key; the previous results stay up
    // (marked as searching) until the new ones land, so the list never flashes empty.
    private val bodies = query
        .map { it.trim() }
        .distinctUntilChanged()
        .debounce { if (it.length < MIN_BODY_QUERY) 0L else DEBOUNCE_MILLIS }
        .transformLatest { q ->
            if (q.length < MIN_BODY_QUERY) {
                emit(BodyResults(q, emptyList(), searching = false))
                return@transformLatest
            }
            emit(BodyResults(q, groups = null, searching = true))
            val hits = try {
                repository.search(q)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e(TAG, "Search failed", e)
                emptyList()
            }
            val groups = SearchText.group(hits)
            emit(BodyResults(q, groups, searching = false, samples = samplesFor(groups)))
        }
        .runningFold(BodyResults("", emptyList(), searching = false)) { previous, next ->
            if (next.groups == null) previous.copy(searching = true) else next
        }
        .flowOn(Dispatchers.Default)

    private val filter: Flow<SpamFilter> = (spam?.changes()?.map { it.filter } ?: flowOf(SpamFilter.EMPTY))
        .catch { e ->
            Log.w(TAG, "Could not read the spam lists", e)
            emit(SpamFilter.EMPTY)
        }

    val state: StateFlow<SearchUiState> = combine(query, people, bodies, conversations, filter) { q, matchedPeople, results, all, spamFilter ->
        // Hits carry the members' names as they were when searched; the list has them as they are now.
        val threads = all.associateBy { it.threadId }
        val groups = results.groups.orEmpty()
        SearchUiState(
            query = q,
            searching = results.searching,
            people = matchedPeople,
            groups = groups.map { g ->
                threads[g.threadId]?.let { g.copy(title = it.title.ifBlank { g.title }, brand = it.brand) } ?: g
            },
            resultsFor = results.query,
            hiddenHits = hiddenHits(groups, all, spamFilter, results.samples),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    /** The hits whose text "Hide each message" hides (incoming texts with a filtered word). */
    private fun hiddenHits(
        groups: List<SearchGroup>,
        all: List<Conversation>,
        filter: SpamFilter,
        samples: Map<Long, ThreadSample>,
    ): Set<String> {
        if (!filter.hidesAnything) return emptySet()
        val byThread = all.associateBy { it.threadId }
        val hidden = HashSet<String>()
        groups.forEach { group ->
            val recipients = byThread[group.threadId]?.recipients.orEmpty()
            val history = if (filter.options.ads == AdsFilter.Off) {
                null
            } else {
                InboxClassifier.history(filter, samples[group.threadId], recipients.firstOrNull()?.address)
            }
            group.hits.forEach { hit ->
                val m = hit.message
                if (m.direction == Direction.Incoming && m.body.isNotBlank() && filter.hides(
                        MessageInput(
                            body = m.body,
                            sender = m.address,
                            senderIsContact = recipients.any { it.displayName != null && Addresses.same(it.address, m.address) },
                            timestampMillis = m.dateMillis,
                            history = history,
                        ),
                    )
                ) {
                    hidden += ConversationEntries.keyOf(m)
                }
            }
        }
        return hidden
    }

    /** Whether the user wrote in each hit thread, and its recent texts: only read while the ad filter is on. */
    private suspend fun samplesFor(groups: List<SearchGroup>): Map<Long, ThreadSample> {
        val ads = try {
            spam?.changes()?.first()?.filter?.options?.ads
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
        if (ads == null || ads == AdsFilter.Off || groups.isEmpty()) return emptyMap()
        return try {
            repository.threadSamples(groups.map { it.threadId }.distinct().take(MAX_SAMPLED_THREADS), InboxClassifier.RECENT)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not read the hit threads", e)
            emptyMap()
        }
    }

    companion object {
        /** Hit threads read for the ad filter's sender history; hits past them are judged by their text. */
        private const val MAX_SAMPLED_THREADS = 40

        /** One letter would match most of the message store; names still match from one. */
        const val MIN_BODY_QUERY = 2
        private const val DEBOUNCE_MILLIS = 250L
        private const val TAG = "Search"
    }
}
