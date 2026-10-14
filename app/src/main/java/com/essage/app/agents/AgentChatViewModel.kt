package com.essage.app.agents

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentHub
import com.essage.core.agents.AgentMessage
import com.essage.core.agents.AgentStore
import com.essage.core.agents.LinkState
import com.essage.core.agents.server.StartResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One agent chat: its messages, the reply being written, and what the user can do. */
class AgentChatViewModel(
    private val agentId: Long,
    private val store: AgentStore,
    private val hub: AgentHub,
) : ViewModel() {

    val agent: StateFlow<Agent?> = store.agentFlow(agentId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Newest first, ready for the bottom-anchored list; null while loading. */
    val entries: StateFlow<List<AgentEntry>?> = combine(store.messages(agentId), hub.busy, hub.streaming) { messages, busy, streaming ->
        AgentEntries.build(messages, typing = agentId in busy && streaming.isEmpty() && messages.none { it.isWaiting() } && !messages.awaitsDecision())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val streaming: StateFlow<Map<Long, String>> = hub.streaming

    val busy: StateFlow<Boolean> = hub.busy.map { agentId in it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val link: StateFlow<LinkState?> = hub.links.map { it[agentId] }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The computer the agent runs on, by name; null for an agent reached by its address. */
    val computer: StateFlow<String?> = combine(agent, store.computers()) { agent, computers ->
        agent?.computerId?.let { id -> computers.firstOrNull { it.id == id }?.name }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var draft by mutableStateOf("")
        private set

    /** Starting the agent on its computer, from the chat. */
    var starting by mutableStateOf(false)
        private set

    /** Claude Code's development channel warning, waiting for the user's OK. */
    var confirmingStart by mutableStateOf(false)
        private set

    /** Why the last start didn't work, until shown. */
    var startError by mutableStateOf<String?>(null)
        private set

    fun start(confirm: Boolean = false) {
        if (starting) return
        confirmingStart = false
        starting = true
        viewModelScope.launch {
            when (val result = hub.start(agentId, confirm)) {
                StartResult.Started -> Unit
                StartResult.NeedsConfirm -> confirmingStart = true
                is StartResult.Failed -> startError = result.message
            }
            starting = false
        }
    }

    fun cancelStart() {
        confirmingStart = false
    }

    fun startErrorShown() {
        startError = null
    }

    fun updateDraft(text: String) {
        draft = text
    }

    fun send(text: String = draft) {
        if (text.isBlank()) return
        hub.send(agentId, text)
        if (text == draft) draft = ""
    }

    fun retry(message: AgentMessage) = hub.retry(message.id)

    fun stop() = hub.stop(agentId)

    fun newSession() = hub.newSession(agentId)

    fun clear() = hub.clear(agentId)

    fun decide(requestId: String, allow: Boolean) = hub.decide(agentId, requestId, allow)

    fun delete(message: AgentMessage) {
        viewModelScope.launch(Dispatchers.IO) { store.deleteMessage(message.id) }
    }

    fun setMuted(muted: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { store.setMuted(agentId, muted) }
    }

    /** While the chat is on screen everything in it counts as read. */
    fun markRead() {
        viewModelScope.launch(Dispatchers.IO) { store.markRead(agentId) }
    }

    /** The agent is parked on a permission card, not writing, so no typing dots. */
    private fun List<AgentMessage>.awaitsDecision() = lastOrNull()?.let {
        it.role == com.essage.core.agents.Role.Permission && it.permission?.decision == null
    } ?: false

    private fun AgentMessage.isWaiting() = role == com.essage.core.agents.Role.Assistant &&
        state == com.essage.core.agents.MessageState.Pending
}
