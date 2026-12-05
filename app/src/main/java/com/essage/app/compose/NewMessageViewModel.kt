package com.essage.app.compose

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.flow.first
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

class NewMessageViewModel(
    private val repository: MessagesRepository,
    private val contactSearch: ContactSearch,
) : ViewModel() {
    private val _state = MutableStateFlow(NewMessageState(contactsAllowed = contactSearch.hasPermission()))
    val state: StateFlow<NewMessageState> = _state.asStateFlow()
    private val query = MutableStateFlow("")
    private var allRecents: List<Recipient> = emptyList()

    init {
        viewModelScope.launch {
            allRecents = try {
                repository.conversations().first()
                    .flatMap { it.recipients }
                    .distinctBy { it.address }
                    .take(50)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("NewMessage", "No recents", e)
                emptyList()
            }
            _state.update { it.copy(recents = filterRecents(it.query)) }
        }
        viewModelScope.launch {
            query.collectLatest { q ->
                delay(120) // let the typing settle before hitting the contacts provider
                val contacts = contactSearch.search(q)
                _state.update { it.copy(contacts = contacts, contactsAllowed = contactSearch.hasPermission()) }
            }
        }
    }

    fun setQuery(value: String) {
        query.value = value
        val trimmed = value.trim()
        val direct = trimmed.takeIf { it.isNotEmpty() && isTextable(it) }?.let(SmsUri::normalizeAddress)
        _state.update { it.copy(query = value, direct = direct, recents = filterRecents(value)) }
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
                state.copy(picked = state.picked + PickedRecipient(normalized, label))
            }
        }
        setQuery("")
    }

    fun remove(address: String) {
        _state.update { state -> state.copy(picked = state.picked.filterNot { it.address == address }) }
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
}
