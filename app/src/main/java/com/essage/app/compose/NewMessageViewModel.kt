package com.essage.app.compose

import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.app.inbox.InboxLists
import com.essage.app.util.Addresses
import com.essage.app.util.SmsUri
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Someone already added to the To line. */
data class PickedRecipient(val address: String, val label: String)

data class NewMessageState(
    val query: String = "",
    /** The query itself, when it is something we can text directly. */
    val direct: String? = null,
    val recents: List<Recipient> = emptyList(),
    val contacts: List<ContactNumber> = emptyList(),
    val contactsAllowed: Boolean = true,
    val opening: Boolean = false,
    /** Recipients gathered so far; two or more start a group thread. */
    val picked: List<PickedRecipient> = emptyList(),
)

/**
 * @param recents who was texted lately, newest first (see [recentsOf]); read once, from the inbox
 * the app already holds, so opening this screen loads no conversations of its own.
 * @param saved keeps the To line and what was typed across rotation and process death.
 */
class NewMessageViewModel(
    private val repository: MessagesRepository,
    private val contactSearch: ContactSearch,
    private val recents: suspend () -> List<Recipient>,
    private val saved: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val _state = MutableStateFlow(restoredState())
    val state: StateFlow<NewMessageState> = _state.asStateFlow()
    private val query = MutableStateFlow(_state.value.query)

    /** Bumped when the contacts permission changed, so the contact list is read again for the same query. */
    private val contactsVersion = MutableStateFlow(0)
    private var allRecents: List<Recipient> = emptyList()

    init {
        viewModelScope.launch {
            allRecents = try {
                recents().distinctBy { it.address }.take(50)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("NewMessage", "No recents", e)
                emptyList()
            }
            _state.update { it.copy(recents = filterRecents(it.query)) }
        }
        viewModelScope.launch {
            combine(query, contactsVersion) { q, _ -> q }.collectLatest { q ->
                delay(120) // let the typing settle before hitting the contacts provider
                val contacts = contactSearch.search(q)
                _state.update { it.copy(contacts = contacts, contactsAllowed = contactSearch.hasPermission()) }
            }
        }
    }

    private fun restoredState(): NewMessageState {
        val query = saved.get<String>(KEY_QUERY).orEmpty()
        val addresses = saved.get<ArrayList<String>>(KEY_PICKED_ADDRESSES).orEmpty()
        val labels = saved.get<ArrayList<String>>(KEY_PICKED_LABELS).orEmpty()
        return NewMessageState(
            query = query,
            direct = directOf(query),
            contactsAllowed = contactSearch.hasPermission(),
            picked = addresses.zip(labels, ::PickedRecipient),
        )
    }

    /** Back from the permission dialog or the app's settings: look at the contacts permission again. */
    fun refreshContactsAccess() {
        val allowed = contactSearch.hasPermission()
        if (allowed == _state.value.contactsAllowed) return
        _state.update { it.copy(contactsAllowed = allowed) }
        // Names are looked up again (the inbox rows too), and the list below reads the address book.
        if (allowed) repository.onContactsPermissionChanged()
        contactsVersion.update { it + 1 }
    }

    fun setQuery(value: String) {
        query.value = value
        saved[KEY_QUERY] = value
        _state.update { it.copy(query = value, direct = directOf(value), recents = filterRecents(value)) }
    }

    private fun directOf(value: String): String? {
        val trimmed = value.trim()
        return trimmed.takeIf { it.isNotEmpty() && isTextable(it) }?.let(SmsUri::normalizeAddress)
    }

    private fun savePicked(picked: List<PickedRecipient>) {
        saved[KEY_PICKED_ADDRESSES] = ArrayList(picked.map { it.address })
        saved[KEY_PICKED_LABELS] = ArrayList(picked.map { it.label })
    }

    /**
     * A tap on a row: with nobody picked yet, jump straight into that thread (as a 1:1);
     * once a group is being gathered, add to it instead.
     */
    fun choose(address: String, label: String, onReady: (threadId: Long, addresses: List<String>) -> Unit) {
        if (_state.value.picked.isEmpty()) open(listOf(address), onReady) else add(address, label)
    }

    /** Adds a recipient to the To line and clears the search. */
    fun add(address: String, label: String) {
        val normalized = SmsUri.normalizeAddress(address)
        if (normalized.isEmpty()) return
        _state.update { state ->
            if (state.picked.any { Addresses.same(it.address, normalized) }) {
                state
            } else {
                state.copy(picked = state.picked + PickedRecipient(normalized, label)).also { savePicked(it.picked) }
            }
        }
        setQuery("")
    }

    fun remove(address: String) {
        _state.update { state -> state.copy(picked = state.picked.filterNot { it.address == address }).also { savePicked(it.picked) } }
    }

    /** Opens the thread with everyone on the To line. */
    fun openPicked(onReady: (threadId: Long, addresses: List<String>) -> Unit) {
        val addresses = _state.value.picked.map { it.address }
        if (addresses.isNotEmpty()) open(addresses, onReady)
    }

    /** Resolves (or creates) the thread for [addresses], then hands it to [onReady]. */
    private fun open(addresses: List<String>, onReady: (threadId: Long, addresses: List<String>) -> Unit) {
        if (_state.value.opening) return
        _state.update { it.copy(opening = true) }
        viewModelScope.launch {
            try {
                val normalized = addresses.map(SmsUri::normalizeAddress)
                val threadId = repository.threadIdFor(normalized)
                onReady(threadId, normalized)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.e("NewMessage", "Could not open thread", e)
            } finally {
                _state.update { it.copy(opening = false) }
            }
        }
    }

    private fun filterRecents(q: String): List<Recipient> {
        val needle = q.trim()
        if (needle.isEmpty()) return allRecents.take(12)
        val digits = Addresses.asciiDigits(needle).filter { it.isDigit() }
        return allRecents.filter { r ->
            r.label.contains(needle, ignoreCase = true) ||
                (digits.isNotEmpty() && Addresses.asciiDigits(r.address).filter { it.isDigit() }.contains(digits))
        }
    }

    private fun isTextable(value: String): Boolean {
        val digits = value.count { it.isDigit() }
        return digits >= 3 && value.all { it.isDigit() || it in "+ ()-." }
    }

    companion object {
        private const val KEY_QUERY = "query"
        private const val KEY_PICKED_ADDRESSES = "picked_addresses"
        private const val KEY_PICKED_LABELS = "picked_labels"

        /** The people of [lists], newest conversation first, each once: who "Recent" offers. */
        fun recentsOf(lists: InboxLists): List<Recipient> =
            (lists.pinned + lists.inbox + lists.archived)
                .sortedByDescending { it.conversation.dateMillis }
                .flatMap { it.conversation.recipients }
                .distinctBy { it.address }
    }
}
