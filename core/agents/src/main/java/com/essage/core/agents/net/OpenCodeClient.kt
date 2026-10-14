package com.essage.core.agents.net

import com.essage.core.agents.TailnetGuard
import java.io.IOException
import java.util.Base64

/** A tool OpenCode wants to run, waiting for the user's answer. */
data class OpenCodePermission(val id: String, val tool: String, val description: String, val preview: String)

/** What `opencode serve` reports about itself. */
data class OpenCodeInfo(val version: String, val v2: Boolean)

/**
 * The `opencode serve` HTTP API, both lines in use: v1 (`opencode-ai` 1.x: `/session`, `/event`)
 * and v2 (`@opencode/cli` 2.x: everything under `/api`). A turn opens the event stream, sends the
 * prompt without waiting, and reads the stream until the session goes idle. Signed in with HTTP
 * Basic, user `opencode`.
 */
class OpenCodeClient(
    private val baseUrl: String,
    password: String?,
    private val allowLocal: Boolean = false,
) {
    private val auth: String? = password?.takeIf { it.isNotBlank() }?.let {
        "Basic " + Base64.getEncoder().encodeToString("opencode:$it".toByteArray(Charsets.UTF_8))
    }

    /**
     * Which API the server speaks. v2 answers `/api/info` with JSON; v1 has no such route (and v2
     * serves its web app, not JSON, on v1's `/global/health`), so v2 is asked first.
     */
    suspend fun info(): OpenCodeInfo = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        val v2 = try {
            @Suppress("UNCHECKED_CAST")
            val info = AgentHttp.json("$baseUrl/api/info", "GET", auth, hook = hook) as? Map<String, Any?>
            (info?.obj("data") ?: info)?.str("version")
        } catch (e: AgentException) {
            if (e.reason == AgentException.Reason.Auth || e.reason == AgentException.Reason.Unreachable) throw e
            null
        }
        if (v2 != null) return@cancellableIo OpenCodeInfo(v2, v2 = true)
        @Suppress("UNCHECKED_CAST")
        val health = AgentHttp.json("$baseUrl/global/health", "GET", auth, hook = hook) as? Map<String, Any?>
        OpenCodeInfo(health?.str("version").orEmpty(), v2 = false)
    }

    /** `provider/model` names the server can run, from its configured providers. */
    suspend fun models(v2: Boolean): List<String> = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        if (v2) return@cancellableIo emptyList()
        @Suppress("UNCHECKED_CAST")
        val body = AgentHttp.json("$baseUrl/config/providers", "GET", auth, hook = hook) as? Map<String, Any?>
        body?.list("providers").orEmpty().flatMap { provider ->
            @Suppress("UNCHECKED_CAST")
            val p = provider as? Map<String, Any?> ?: return@flatMap emptyList()
            val id = p.str("id") ?: return@flatMap emptyList()
            p.obj("models")?.keys.orEmpty().map { "$id/$it" }
        }
    }

    /** A new session for a chat; its id is kept for the turns that follow. */
    suspend fun createSession(v2: Boolean, title: String): String = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        val url = if (v2) "$baseUrl/api/session" else "$baseUrl/session"
        @Suppress("UNCHECKED_CAST")
        val body = AgentHttp.json(url, "POST", auth, mapOf("title" to title), hook = hook) as? Map<String, Any?>
        val session = if (v2) body?.obj("data") ?: body else body
        session?.str("id") ?: throw AgentException("OpenCode didn't start a session.", AgentException.Reason.Protocol)
    }

    /**
     * Sends [text] to [session] and streams the reply: [onText] gets the whole reply so far each
     * time it grows, [onPermission] each tool question. Returns the final text. [model] is
     * `provider/model` or blank for the server's default. Cancelling drops the stream (the caller
     * aborts the run with [abort]).
     */
    suspend fun turn(
        v2: Boolean,
        session: String,
        text: String,
        model: String,
        onText: (String) -> Unit,
        onPermission: (OpenCodePermission) -> Unit,
    ): String = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        val events = AgentHttp.open(
            url = if (v2) "$baseUrl/api/event" else "$baseUrl/event",
            method = "GET",
            token = auth,
            accept = "text/event-stream",
            // OpenCode sends a heartbeat every 10 s.
            readTimeoutMs = 60_000,
            hook = hook,
        )
        val host = events.url.host
        try {
            val reader = SseReader(events.inputStream)
            val tracker = OpenCodeTurn(session, onText, onPermission)
            prompt(v2, session, text, model)
            while (!tracker.done) {
                val event = reader.next() ?: throw AgentException("OpenCode closed the connection mid-reply.", AgentException.Reason.Unreachable)
                val data = Json.parseObject(event.data) ?: continue
                tracker.accept(data)
            }
            tracker.error?.let { throw AgentException(it, AgentException.Reason.Server) }
            tracker.text()
        } catch (e: IOException) {
            if (hook.isCancelled) throw e
            throw AgentHttp.describe(e, host)
        } finally {
            events.disconnect()
        }
    }

    private fun prompt(v2: Boolean, session: String, text: String, model: String) {
        val (providerId, modelId) = model.split('/', limit = 2).let { if (it.size == 2) it[0] to it[1] else null to null }
        if (v2) {
            AgentHttp.json("$baseUrl/api/session/$session/prompt", "POST", auth, mapOf("text" to text), readTimeoutMs = 60_000)
        } else {
            val body = buildMap<String, Any?> {
                put("parts", listOf(mapOf("type" to "text", "text" to text)))
                if (providerId != null && modelId != null) put("model", mapOf("providerID" to providerId, "modelID" to modelId))
            }
            AgentHttp.json("$baseUrl/session/$session/prompt_async", "POST", auth, body, readTimeoutMs = 60_000)
        }
    }

    suspend fun abort(v2: Boolean, session: String) {
        cancellableIo { hook ->
            TailnetGuard.check(baseUrl, allowLocal)
            val url = if (v2) "$baseUrl/api/session/$session/interrupt" else "$baseUrl/session/$session/abort"
            AgentHttp.json(url, "POST", auth, emptyMap<String, Any?>(), hook = hook)
        }
    }

    /** Answers a tool question: once, or no. */
    suspend fun answer(v2: Boolean, session: String, requestId: String, allow: Boolean) {
        cancellableIo { hook ->
            TailnetGuard.check(baseUrl, allowLocal)
            if (v2) {
                AgentHttp.json(
                    "$baseUrl/api/session/$session/permission/$requestId/reply",
                    "POST",
                    auth,
                    mapOf("decision" to if (allow) "once" else "reject"),
                    hook = hook,
                )
            } else {
                AgentHttp.json(
                    "$baseUrl/permission/$requestId/reply",
                    "POST",
                    auth,
                    mapOf("reply" to if (allow) "once" else "reject"),
                    hook = hook,
                )
            }
        }
    }
}

/**
 * Follows one turn of [session] on OpenCode's event stream (either API line): collects the
 * assistant's text parts in order, reports tool questions, and notices when the session is done.
 */
internal class OpenCodeTurn(
    private val session: String,
    private val onText: (String) -> Unit,
    private val onPermission: (OpenCodePermission) -> Unit,
) {
    private class Part(var type: String?, val messageId: String, var text: String = "", var synthetic: Boolean = false)

    private val roles = HashMap<String, String>()
    private val parts = LinkedHashMap<String, Part>()
    private val asked = HashSet<String>()
    private var started = false
    private var lastSent = ""

    var done = false
        private set
    var error: String? = null
        private set

    fun text(): String = parts.values
        .filter { (it.type == null || it.type == "text") && !it.synthetic && roles[it.messageId] != "user" && it.text.isNotBlank() }
        .joinToString("\n\n") { it.text.trim() }

    fun accept(event: Map<String, Any?>) {
        val type = event.str("type") ?: return
        // v1 puts the payload in "properties", v2 in "data".
        val p = event.obj("properties") ?: event.obj("data") ?: return
        val sessionId = p.str("sessionID") ?: p.obj("info")?.str("sessionID") ?: p.obj("part")?.str("sessionID")
        if (sessionId != null && sessionId != session) return
        when (type) {
            "message.updated" -> {
                val info = p.obj("info") ?: return
                val id = info.str("id") ?: return
                info.str("role")?.let { roles[id] = it }
                if (info.str("role") == "assistant") started = true
                info.obj("error")?.let { error = describeError(it) }
            }
            "message.part.updated" -> {
                val part = p.obj("part") ?: return
                val id = part.str("id") ?: return
                val messageId = part.str("messageID") ?: return
                val entry = parts.getOrPut(id) { Part(part.str("type"), messageId) }
                entry.type = part.str("type") ?: entry.type
                entry.synthetic = part["synthetic"] == true
                if (entry.type == "text") {
                    part.str("text")?.let { entry.text = it }
                    // 1.0 / 1.1 sent the growth as "delta" with a snapshot; the snapshot wins.
                }
                if (entry.type == "text" && roles[messageId] != "user") started = true
                publish()
            }
            "message.part.delta" -> {
                if (p.str("field") != null && p.str("field") != "text") return
                val id = p.str("partID") ?: return
                val messageId = p.str("messageID") ?: return
                val entry = parts.getOrPut(id) { Part(null, messageId) }
                entry.text += p.str("delta").orEmpty()
                started = true
                publish()
            }
            // v2
            "session.text.delta" -> {
                val id = (p.str("assistantMessageID") ?: "m") + ":" + (p["ordinal"]?.toString() ?: "0")
                val entry = parts.getOrPut(id) { Part("text", p.str("assistantMessageID").orEmpty()) }
                entry.text += p.str("delta").orEmpty()
                started = true
                publish()
            }
            "session.text.ended" -> {
                val id = (p.str("assistantMessageID") ?: "m") + ":" + (p["ordinal"]?.toString() ?: "0")
                val entry = parts.getOrPut(id) { Part("text", p.str("assistantMessageID").orEmpty()) }
                p.str("text")?.let { entry.text = it }
                publish()
            }
            "permission.asked", "permission.updated" -> {
                val id = p.str("id") ?: return
                if (!asked.add(id)) return
                // v1: permission + patterns; v2: action + resources.
                val tool = p.str("permission") ?: p.str("action") ?: p.str("type") ?: "tool"
                val patterns = (p.list("patterns") ?: p.list("resources"))?.mapNotNull { it as? String }.orEmpty()
                val title = p.str("title")
                val preview = p.obj("metadata")?.let { meta ->
                    meta.str("command") ?: meta.str("filepath") ?: meta.str("path") ?: meta.str("diff")
                }
                onPermission(
                    OpenCodePermission(
                        id = id,
                        tool = tool,
                        description = title ?: patterns.joinToString(", ").ifEmpty { tool },
                        preview = (preview ?: patterns.joinToString("\n")).take(PREVIEW),
                    ),
                )
            }
            "session.status" -> {
                val status = p.obj("status")?.str("type") ?: p.str("status") ?: p.str("type")
                if (status == "busy") started = true
                if (status == "idle" && started) done = true
            }
            "session.idle" -> if (started) done = true
            "session.error" -> {
                error = p.obj("error")?.let(::describeError) ?: "OpenCode reported an error."
                done = true
            }
            "session.execution.succeeded" -> done = true
            "session.execution.failed" -> {
                error = p.obj("error")?.let(::describeError) ?: "OpenCode couldn't finish the reply."
                done = true
            }
            "session.execution.interrupted" -> done = true
        }
    }

    private fun publish() {
        val now = text()
        if (now != lastSent) {
            lastSent = now
            onText(now)
        }
    }

    private fun describeError(error: Map<String, Any?>): String {
        val data = error.obj("data")
        return data?.str("message") ?: error.str("message") ?: error.str("name")?.let { "OpenCode: $it" } ?: "OpenCode reported an error."
    }

    private companion object {
        const val PREVIEW = 600
    }
}
