package com.essage.core.agents

import android.util.Log
import com.essage.core.agents.net.AgentException
import com.essage.core.agents.net.ChannelClient
import com.essage.core.agents.net.ChannelEvent
import com.essage.core.agents.net.ChatTurn
import com.essage.core.agents.net.OpenAiClient
import com.essage.core.agents.net.OpenCodeClient
import com.essage.core.agents.net.OpenCodePermission
import com.essage.core.agents.server.AgentLauncher
import com.essage.core.agents.server.ComputerLinks
import com.essage.core.agents.server.Liveness
import com.essage.core.agents.server.StartResult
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

    /** Its [computer] answers, but Claude Code isn't running there; the user can start it. */
    data class Stopped(val computer: String) : LinkState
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
    /** SSH links to the computers agents were set up on; null leaves those agents unreachable. */
    private val computers: ComputerLinks? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val launcher = computers?.let { AgentLauncher(store, it) }

    /** Which API each OpenCode agent's server speaks (true: v2), learnt on first use. */
    private val openCodeV2 = ConcurrentHashMap<Long, Boolean>()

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

    /** Stops the reply being written (Claude Code can't be interrupted from here). */
    fun stop(agentId: Long) {
        runs[agentId]?.cancel()
    }

    /**
     * Starts an agent again on its computer. Claude Code first answers [StartResult.NeedsConfirm]:
     * the user confirms its development channel warning, then this runs again with [confirm].
     */
    suspend fun start(agentId: Long, confirm: Boolean = false): StartResult {
        val agent = io { store.agent(agentId) } ?: return StartResult.Failed("This agent was removed.")
        val launcher = launcher ?: return StartResult.Failed("Essage can't start ${agent.name}.")
        val result = io { launcher.start(agent, confirm) }
        if (result == StartResult.Started && !agent.kind.isRequestResponse) {
            listeners.remove(agentId)?.cancel()
            listen(agentId)
        }
        return result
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
                if (agent.kind == AgentKind.OpenCode) {
                    val session = io { store.remoteSession(agentId) } ?: return@launch
                    val (url, local) = endpoint(agent)
                    OpenCodeClient(url, io { store.token(agentId) }, local).answer(openCodeV2[agentId] == true, session, requestId, allow)
                    return@launch
                }
                channel(agent).decide(requestId, allow)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Permission answer not delivered", e)
                io {
                    store.decide(agentId, requestId, decision)
                    store.insert(agentId, Role.Notice, "Your answer didn't reach ${agent.name}: ${explainNow(agent, e)}", MessageState.Failed)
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

    private suspend fun stream(agent: Agent, replyId: Long, healed: Boolean = false) {
        val text = StringBuilder()
        var lastFlush = clock()
        try {
            val (url, local) = endpoint(agent)
            if (agent.kind == AgentKind.OpenCode) {
                openCode(agent, replyId, url, local, text)
                return
            }
            val client = OpenAiClient(url, io { store.token(agent.id) }, local)
            val turns = io { history(agent, replyId) }
            client.complete(
                model = agent.model.ifBlank { agent.kind.defaultModel },
                turns = turns,
                user = if (agent.kind == AgentKind.OpenClaw) "essage:${agent.sessionId}" else null,
                headers = if (agent.kind == AgentKind.Hermes) mapOf("X-Hermes-Session-Id" to "essage-${agent.sessionId}") else emptyMap(),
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
            // An agent on a computer may just need its link renewed or the agent started again.
            if (!healed && text.isEmpty() && isUnreachable(e) && heal(agent)) {
                _streaming.update { it - replyId }
                return stream(agent, replyId, healed = true)
            }
            io { store.update(replyId, text = text.toString().trim(), state = MessageState.Failed, error = explainNow(agent, e)) }
        } finally {
            _streaming.update { it - replyId }
        }
    }

    /** One OpenCode turn: the new message out, the reply and any tool questions in from its event stream. */
    private suspend fun openCode(agent: Agent, replyId: Long, url: String, local: Boolean, text: StringBuilder) {
        val client = OpenCodeClient(url, io { store.token(agent.id) }, local)
        val v2 = openCodeV2[agent.id] ?: client.info().v2.also { openCodeV2[agent.id] = it }
        val message = io { store.readMessages(agent.id) }.lastOrNull { it.role == Role.User }?.text ?: return
        var session = io { store.remoteSession(agent.id) } ?: client.createSession(v2, "Essage").also { id -> io { store.setRemoteSession(agent.id, id) } }
        var lastFlush = clock()
        val onText: (String) -> Unit = { now ->
            text.setLength(0)
            text.append(now)
            _streaming.update { it + (replyId to now) }
            if (clock() - lastFlush > FLUSH_MS) {
                lastFlush = clock()
                store.update(replyId, text = now)
            }
        }
        val onPermission: (OpenCodePermission) -> Unit = { asked ->
            val request = PermissionRequest(asked.id, asked.tool, asked.description, asked.preview)
            val id = store.insertOnce(agent.id, Role.Permission, asked.description, "perm-${asked.id}", request)
            if (id != null) store.message(id)?.let { events.onPermission(agent, it) }
        }
        val reply = try {
            try {
                client.turn(v2, session, message, agent.model, onText, onPermission)
            } catch (e: AgentException) {
                // The server forgot the session (reinstalled, data cleared): start a new one.
                if (e.reason != AgentException.Reason.NotFound) throw e
                session = client.createSession(v2, "Essage")
                io { store.setRemoteSession(agent.id, session) }
                client.turn(v2, session, message, agent.model, onText, onPermission)
            }
        } catch (e: CancellationException) {
            val stopped = session
            scope.launch { runCatching { client.abort(v2, stopped) } }
            throw e
        }
        if (reply.isBlank()) {
            io { store.update(replyId, text = "", state = MessageState.Failed, error = "${agent.name} sent an empty reply.") }
        } else {
            io { store.update(replyId, text = reply.trim(), state = MessageState.Done) }
            io { store.message(replyId) }?.let { events.onReply(agent, it) }
        }
    }

    /** What a stateless agent is sent: the system prompt, then this session's finished turns. */
    private fun history(agent: Agent, replyId: Long): List<ChatTurn> {
        val messages = store.readMessages(agent.id)
        if (agent.kind.keepsSession) {
            // The server keeps the session; it only needs what is new.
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
            io { store.update(messageId, state = MessageState.Failed, error = explainNow(agent, e)) }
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
                    channel(agent).listen(
                        after = agent.eventCursor,
                        onOpen = {
                            backoff = 2_000L
                            _links.update { it + (agentId to LinkState.Online) }
                        },
                    ) { event -> handle(agentId, event) }
                    // A clean end: the bridge restarted. Try again soon.
                    _links.update { it + (agentId to LinkState.Offline("${agent.name} closed the connection.")) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _links.update { it + (agentId to offline(agent, e)) }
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

    /** The models [agentId]'s server offers (`provider/model` for OpenCode); empty when it lists none. */
    suspend fun models(agentId: Long): List<String> = try {
        val agent = io { store.agent(agentId) }
        if (agent == null || !agent.kind.usesModel) {
            emptyList()
        } else {
            val (url, local) = endpoint(agent)
            val token = io { store.token(agentId) }
            if (agent.kind == AgentKind.OpenCode) {
                val client = OpenCodeClient(url, token, local)
                client.models(openCodeV2[agentId] ?: client.info().v2.also { openCodeV2[agentId] = it })
            } else {
                OpenAiClient(url, token, local).models()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    private suspend fun channel(agent: Agent): ChannelClient {
        val (url, local) = endpoint(agent)
        return ChannelClient(url, io { store.token(agent.id) }, local)
    }

    // ---- Agents on the user's computers ---------------------------------------------------------

    /** Where to reach [agent] now: its own address, or the phone end of a forward to its computer. */
    private suspend fun endpoint(agent: Agent): Pair<String, Boolean> {
        val links = computers
        if (agent.computerId == null || links == null) return agent.baseUrl to allowLocal
        return io { links.baseUrl(agent) } to true
    }

    private fun isUnreachable(e: Exception): Boolean =
        (e as? AgentException)?.reason == AgentException.Reason.Unreachable

    /**
     * After [agent] couldn't be reached: renews the SSH link and, when the computer answers but
     * the agent doesn't, starts the agent again (not Claude Code, which needs the user's
     * confirmation). True when it is worth trying again.
     */
    private suspend fun heal(agent: Agent): Boolean {
        val computerId = agent.computerId ?: return false
        val links = computers ?: return false
        val launcher = launcher ?: return false
        io { links.drop(computerId) }
        return when (io { launcher.liveness(agent) }) {
            Liveness.Up -> true
            Liveness.Down -> agent.kind != AgentKind.ClaudeCode && io { launcher.start(agent) } == StartResult.Started
            Liveness.Unreachable -> false
        }
    }

    /** The link state after the Claude Code stream of [agent] failed with [e]. */
    private suspend fun offline(agent: Agent, e: Exception): LinkState {
        val reason = explain(agent, e)
        val computerId = agent.computerId ?: return LinkState.Offline(reason)
        val launcher = launcher ?: return LinkState.Offline(reason)
        return when (io { launcher.liveness(agent) }) {
            Liveness.Down -> LinkState.Stopped(io { store.computer(computerId)?.name } ?: "your computer")
            Liveness.Unreachable -> {
                computers?.let { links -> io { links.drop(computerId) } }
                LinkState.Offline(reason)
            }
            Liveness.Up -> LinkState.Offline(reason)
        }
    }

    /** [e] in words for the user; for an agent on a computer, its name rather than the forward's address. */
    private suspend fun explain(agent: Agent, e: Exception): String = io { explainNow(agent, e) }

    private fun explainNow(agent: Agent, e: Exception): String {
        val text = (e as? AgentException)?.message ?: "Something went wrong: ${e.message ?: e.javaClass.simpleName}"
        val computerId = agent.computerId ?: return text
        val name = store.computer(computerId)?.name ?: return text
        return text.replace("127.0.0.1", name)
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val TAG = "AgentHub"
        const val FLUSH_MS = 1_000L

        /** Turns of history sent to a stateless agent; older ones fall off. */
        const val MAX_HISTORY = 60
    }
}
