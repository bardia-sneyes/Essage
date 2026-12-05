package com.essage.app.search

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.data.ConversationPrefs
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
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
) {
    val hitCount: Int get() = groups.sumOf { it.hits.size }
}

private data class BodyResults(val query: String, val groups: List<SearchGroup>?, val searching: Boolean)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SearchViewModel(
    private val repository: MessagesRepository,
    /** For the names the user gave groups; without it threads are known by their members only. */
    private val prefs: ConversationPrefs? = null,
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
            emit(BodyResults(q, SearchText.group(hits), searching = false))
        }
        .runningFold(BodyResults("", emptyList(), searching = false)) { previous, next ->
            if (next.groups == null) previous.copy(searching = true) else next
        }
        .flowOn(Dispatchers.Default)

    val state: StateFlow<SearchUiState> = combine(query, people, bodies, conversations) { q, matchedPeople, results, all ->
        // Message hits carry the members' names; a named group shows its own.
        val names = all.mapNotNull { c -> c.customTitle?.let { c.threadId to it } }.toMap()
        SearchUiState(
            query = q,
            searching = results.searching,
            people = matchedPeople,
            groups = results.groups.orEmpty().map { g -> names[g.threadId]?.let { g.copy(title = it) } ?: g },
            resultsFor = results.query,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    companion object {
        /** One letter would match most of the message store; names still match from one. */
        const val MIN_BODY_QUERY = 2
        private const val DEBOUNCE_MILLIS = 180L
        private const val TAG = "Search"
    }
}
