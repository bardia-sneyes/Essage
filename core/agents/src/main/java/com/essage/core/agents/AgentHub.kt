package com.essage.core.agents

import android.util.Log
import com.essage.core.agents.net.AgentException
import com.essage.core.agents.net.ChannelClient
import com.essage.core.agents.net.ChannelEvent
import com.essage.core.agents.net.ChatTurn
import com.essage.core.agents.net.OpenAiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The link to a Claude Code bridge, as the chat header shows it. */
sealed interface LinkState {
    data object Idle : LinkState
    data object Connecting : LinkState
    data object Online : LinkState

    /** Retrying after [error] (what went wrong, for the user). */
    data class Offline(val error: String) : LinkState
}

/** What the app does when something arrives while the user may not be looking. */
interface AgentEvents {
    /** A finished reply from [agent] (a stream that completed, or a Claude Code message). */
    fun onReply(agent: Agent, message: AgentMessage) {}

    /** Claude Code asks to run a tool. */
    fun onPermission(agent: Agent, message: AgentMessage) {}
}

/** The result of "Test connection" on the add-agent screen. */
sealed interface ProbeResult {
    /** [models] the server lists (OpenAI-style), or [session] the Claude Code bridge reports. */
    data class Ok(val models: List<String> = emptyList(), val session: String? = null) : ProbeResult
    data class Failed(val error: String) : ProbeResult
}

/**
 * Runs every agent conversation: sends what the user types, streams replies into [AgentStore],
 * and keeps the event streams of Claude Code agents open while [setListening] says so.
 *
 * Live text of a reply being streamed is in [streaming] (message id -> text so far); the store
 * gets it in steps and in full at the end. Lives as long as the process ([scope]).
 */
class AgentHub(
    private val store: AgentStore,
    private val scope: CoroutineScope,
    /** Debug builds: also allow loopback and the emulator's host (see [TailnetGuard]). */
    private val allowLocal: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var events: AgentEvents = object : AgentEvents {}

    private val _streaming = MutableStateFlow<Map<Long, String>>(emptyMap())
    val streaming: StateFlow<Map<Long, String>> = _streaming.asStateFlow()

    /** Agents writing a reply right now. */
    private val _busy = MutableStateFlow<Set<Long>>(emptySet())
    val busy: StateFlow<Set<Long>> = _busy.asStateFlow()

    private val _links = MutableStateFlow<Map<Long, LinkState>>(emptyMap())
    val links: StateFlow<Map<Long, LinkState>> = _links.asStateFlow()

    private val runs = ConcurrentHashMap<Long, Job>()
    private val locks = ConcurrentHashMap<Long, Mutex>()
    private val listeners = ConcurrentHashMap<Long, Job>()
    @Volatile private var listening = false

    init {
        // A reply that was streaming when the process died never finishes.
        scope.launch(Dispatchers.IO) {
            try {
                store.failInterrupted("Interrupted. Tap to try again.")
            } catch (e: Exception) {
                Log.w(TAG, "Could not tidy up interrupted replies", e)
            }
        }
    }

    // ---- Sending --------------------------------------------------------------------------------

    fun send(agentId: Long, text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        scope.launch {
            val agent = io { store.agent(agentId) } ?: return@launch
            if (agent.kind.isRequestResponse) {
                io { store.insert(agentId, Role.User, body, MessageState.Done) }
                complete(agent)
            } else {
                val id = UUID.randomUUID().toString()
                val messageId = io { store.insert(agentId, Role.User, body, MessageState.Pending, remoteId = id) }
                deliver(agent, messageId, id, body)
            }
        }
    }

    /** Tap on a failed message: resends a user message, or asks again for a failed reply. */
    fun retry(messageId: Long) {
        scope.launch {
            val message = io { store.message(messageId) } ?: return@launch
            val agent = io { store.agent(message.agentId) } ?: return@launch
            when (message.role) {
                Role.User -> if (!agent.kind.isRequestResponse) {
                    io { store.update(messageId, state = MessageState.Pending, clearError = true) }
                    deliver(agent, messageId, message.remoteId ?: UUID.randomUUID().toString(), message.text)
                } else {
                    complete(agent)
                }
                Role.Assistant -> if (agent.kind.isRequestResponse) {
                    io { store.deleteMessage(messageId) }
                    complete(agent)
                }
                else -> Unit
            }
        }
    }

    /** Stops the reply being written (stateless agents; Claude Code can't be interrupted from here). */
    fun stop(agentId: Long) {
        runs[agentId]?.cancel()
    }

    fun newSession(agentId: Long) {
        stop(agentId)
        scope.launch { io { store.newSession(agentId) } }
    }

    fun clear(agentId: Long) {
        stop(agentId)
        scope.launch { io { store.clear(agentId) } }
    }

    fun decide(agentId: Long, requestId: String, allow: Boolean) {
        scope.launch {
            val agent = io { store.agent(agentId) } ?: return@launch
            val decision = if (allow) Decision.Allow else Decision.Deny
            io { store.decide(agentId, requestId, decision) }
            try {
                channel(agent).decide(requestId, allow)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Permission answer not delivered", e)
                io {
                    store.decide(agentId, requestId, decision)
                    store.insert(agentId, Role.Notice, "Your answer didn't reach ${agent.name}: ${e.message}", MessageState.Failed)
                }
            }
        }
    }

    /** One request-response run: the history (or the new message) out, the reply streamed back. */
    private suspend fun complete(agent: Agent) {
        val lock = locks.getOrPut(agent.id) { Mutex() }
        lock.withLock {
            val replyId = io { store.insert(agent.id, Role.Assistant, "", MessageState.Pending) }
            val job = scope.launch { stream(agent, replyId) }
            runs[agent.id] = job
            _busy.update { it + agent.id }
            try {
                job.join()
            } finally {
                runs.remove(agent.id, job)
                _busy.update { it - agent.id }
            }
        }
    }

    private suspend fun stream(agent: Agent, replyId: Long) {
        val client = OpenAiClient(agent.baseUrl, io { store.token(agent.id) }, allowLocal)
        val turns = io { history(agent, replyId) }
        val text = StringBuilder()
        var lastFlush = clock()
        try {
            client.complete(
                model = agent.model.ifBlank { agent.kind.defaultModel },
                turns = turns,
                user = if (agent.kind == AgentKind.OpenClaw) "essage:${agent.sessionId}" else null,
            ) { piece ->
                text.append(piece)
                val now = text.toString()
                _streaming.update { it + (replyId to now) }
                // Written through now and then, so a crash mid-reply keeps most of it.
                if (clock() - lastFlush > FLUSH_MS) {
                    lastFlush = clock()
                    store.update(replyId, text = now)
                }
            }
            val reply = text.toString().trim()
            if (reply.isEmpty()) {
                io { store.update(replyId, text = "", state = MessageState.Failed, error = "${agent.name} sent an empty reply.") }
            } else {
                io { store.update(replyId, text = reply, state = MessageState.Done) }
                io { store.message(replyId) }?.let { events.onReply(agent, it) }
            }
        } catch (e: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) {
                io {
                    if (text.isBlank()) {
                        store.deleteMessage(replyId)
                    } else {
                        store.update(replyId, text = text.toString().trim(), state = MessageState.Stopped)
                    }
                }
            }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Reply from ${agent.name} failed", e)
            val reason = (e as? AgentException)?.message ?: "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
            io { store.update(replyId, text = text.toString().trim(), state = MessageState.Failed, error = reason) }
        } finally {
            _streaming.update { it - replyId }
        }
    }

    /** What a stateless agent is sent: the system prompt, then this session's finished turns. */
    private fun history(agent: Agent, replyId: Long): List<ChatTurn> {
        val messages = store.readMessages(agent.id)
        if (agent.kind == AgentKind.OpenClaw) {
            // The gateway keeps the session; it only needs what is new.
            val last = messages.lastOrNull { it.role == Role.User }
            return listOfNotNull(last?.let { ChatTurn("user", it.text) })
        }
        val session = messages.filter { it.sessionId == agent.sessionId && it.id != replyId }
        val turns = session.mapNotNull { message ->
            when {
                message.role == Role.User -> ChatTurn("user", message.text)
                message.role == Role.Assistant && message.text.isNotBlank() &&
                    (message.state == MessageState.Done || message.state == MessageState.Stopped) -> ChatTurn("assistant", message.text)
                else -> null
            }
        }.takeLast(MAX_HISTORY)
        val system = agent.systemPrompt.takeIf { it.isNotBlank() }?.let { ChatTurn("system", it) }
        return listOfNotNull(system) + turns
    }

    /** A message to Claude Code: POSTed to the bridge; the reply comes back on the event stream. */
    private suspend fun deliver(agent: Agent, messageId: Long, remoteId: String, text: String) {
        try {
            channel(agent).send(remoteId, text)
            io { store.update(messageId, state = MessageState.Done, clearError = true) }
            _busy.update { it + agent.id }
            // Sending is a good moment to make sure the replies have a way back.
            if (listeners[agent.id]?.isActive != true) listen(agent.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Message to ${agent.name} not delivered", e)
            val reason = (e as? AgentException)?.message ?: "Not delivered: ${e.message}"
            io { store.update(messageId, state = MessageState.Failed, error = reason) }
        }
    }

    // ---- Claude Code event streams --------------------------------------------------------------

    /**
     * On while the app is in front (or the background connection is on): every Claude Code agent
     * keeps its event stream open. Off: the streams close.
     */
    fun setListening(on: Boolean) {
        listening = on
        if (on) {
            scope.launch {
                io { store.readAgents() }.filter { !it.kind.isRequestResponse }.forEach { listen(it.id) }
            }
        } else {
            listeners.values.forEach { it.cancel() }
            listeners.clear()
            _links.value = emptyMap()
        }
    }

    /** Re-reads the agent list after an add / edit / delete: new streams open, stale ones close. */
    fun refresh() {
        scope.launch {
            val agents = io { store.readAgents() }
            val ids = agents.filter { !it.kind.isRequestResponse }.mapTo(HashSet()) { it.id }
            listeners.keys.filter { it !in ids }.forEach { id ->
                listeners.remove(id)?.cancel()
                _links.update { it - id }
            }
            // An edited address or token takes effect on a fresh connection.
            ids.forEach { id ->
                listeners.remove(id)?.cancel()
                if (listening) listen(id)
            }
        }
    }

    private fun listen(agentId: Long) {
        val existing = listeners[agentId]
        if (existing?.isActive == true) return
        listeners[agentId] = scope.launch {
            var backoff = 2_000L
            while (isActive) {
                val agent = io { store.agent(agentId) } ?: break
                _links.update { it + (agentId to LinkState.Connecting) }
                try {
                    var online = false
                    channel(agent).listen(agent.eventCursor) { event ->
                        if (!online) {
                            online = true
                            _links.update { it + (agentId to LinkState.Online) }
                        }
                        backoff = 2_000L
                        handle(agentId, event)
                    }
                    // A clean end: the bridge restarted. Try again soon.
                    _links.update { it + (agentId to LinkState.Offline("${agent.name} closed the connection.")) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val reason = (e as? AgentException)?.message ?: (e.message ?: "Connection failed")
                    _links.update { it + (agentId to LinkState.Offline(reason)) }
                    _busy.update { it - agentId }
                }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    /** Called on the stream's reading thread, in order. */
    private fun handle(agentId: Long, event: ChannelEvent) {
        val agent = store.agent(agentId) ?: return
        when (event) {
            is ChannelEvent.Reply -> {
                val id = store.insertOnce(agentId, Role.Assistant, event.text, event.id, createdAt = event.ts.coerceAtMost(clock()))
                if (id != null) store.message(id)?.let { events.onReply(agent, it) }
            }
            is ChannelEvent.Permission -> {
                val request = PermissionRequest(event.requestId, event.toolName, event.description, event.inputPreview)
                val id = store.insertOnce(agentId, Role.Permission, event.description, "perm-${event.requestId}", request)
                if (id != null) store.message(id)?.let { events.onPermission(agent, it) }
            }
            is ChannelEvent.PermissionResolved -> {
                val known = store.findRemote(agentId, "perm-${event.requestId}")
                if (known?.permission?.decision == null) {
                    store.decide(agentId, event.requestId, if (event.allow) Decision.Allow else Decision.Deny)
                }
            }
            is ChannelEvent.Status -> _busy.update { if (event.working) it + agentId else it - agentId }
            is ChannelEvent.Ack -> store.findRemote(agentId, event.id)?.let { sent ->
                if (sent.state != MessageState.Done) store.update(sent.id, state = MessageState.Done, clearError = true)
            }
            is ChannelEvent.Other -> Unit
        }
        store.setCursor(agentId, event.seq)
    }

    // ---- Add / edit -----------------------------------------------------------------------------

    /** "Test connection": reaches the server with what the form holds, without saving anything. */
    suspend fun probe(kind: AgentKind, baseUrl: String, token: String?): ProbeResult = try {
        if (kind.isRequestResponse) {
            val models = try {
                OpenAiClient(baseUrl, token, allowLocal).models()
            } catch (e: AgentException) {
                // Not every server lists models; reaching it and getting past the token is enough.
                if (e.reason == AgentException.Reason.NotFound) emptyList() else throw e
            }
            ProbeResult.Ok(models = models)
        } else {
            ProbeResult.Ok(session = ChannelClient(baseUrl, token, allowLocal).info().session)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AgentException) {
        ProbeResult.Failed(e.message ?: "Couldn't connect.")
    } catch (e: Exception) {
        ProbeResult.Failed(e.message ?: "Couldn't connect.")
    }

    private suspend fun channel(agent: Agent) = ChannelClient(agent.baseUrl, io { store.token(agent.id) }, allowLocal)

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val TAG = "AgentHub"
        const val FLUSH_MS = 1_000L

        /** Turns of history sent to a stateless agent; older ones fall off. */
        const val MAX_HISTORY = 60
    }
}
