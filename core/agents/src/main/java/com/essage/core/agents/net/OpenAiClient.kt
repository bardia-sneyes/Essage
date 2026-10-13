package com.essage.core.agents.net

import com.essage.core.agents.TailnetGuard

import java.io.IOException
import java.net.HttpURLConnection

/** One turn of the chat as OpenAI's API names it: role is system, user or assistant. */
data class ChatTurn(val role: String, val content: String)

/** How a streamed reply ended. */
data class Completion(val text: String, val finishReason: String?)

/**
 * The OpenAI chat completions API as served by Ollama, LM Studio, LiteLLM, vLLM, the OpenClaw
 * gateway and others: `POST {base}/v1/chat/completions` with `stream: true`, read back as
 * server-sent events of `choices[0].delta.content` until `data: [DONE]`. A server that ignores
 * `stream` and answers with one JSON body works too.
 */
class OpenAiClient(
    private val baseUrl: String,
    private val token: String?,
    private val allowLocal: Boolean = false,
) {
    /** The model ids `GET /v1/models` lists (empty when the server has no such route). */
    suspend fun models(): List<String> = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        val body = AgentHttp.json("$baseUrl/v1/models", "GET", token, hook = hook) as? Map<*, *>
        (body?.get("data") as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("id") as? String }
    }

    /**
     * Streams a reply to [turns], calling [onDelta] with each new piece of text as it arrives.
     * [user] names the conversation for servers that keep sessions (OpenClaw). Cancelling the
     * coroutine drops the connection.
     */
    suspend fun complete(
        model: String,
        turns: List<ChatTurn>,
        user: String? = null,
        /** Extra request headers (Hermes names its session with one). */
        headers: Map<String, String> = emptyMap(),
        onDelta: (String) -> Unit,
    ): Completion = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        val request = buildMap<String, Any?> {
            if (model.isNotBlank()) put("model", model)
            put("messages", turns.map { mapOf("role" to it.role, "content" to it.content) })
            put("stream", true)
            if (!user.isNullOrBlank()) put("user", user)
        }
        val connection = AgentHttp.open(
            url = "$baseUrl/v1/chat/completions",
            method = "POST",
            token = token,
            body = request,
            accept = "text/event-stream, application/json",
            headers = headers,
            hook = hook,
        )
        val host = connection.url.host
        try {
            val type = connection.contentType.orEmpty().lowercase()
            if (type.startsWith("text/event-stream")) readStream(connection, onDelta) else readWhole(connection, host, onDelta)
        } catch (e: IOException) {
            if (hook.isCancelled) throw e
            throw AgentHttp.describe(e, host)
        } finally {
            connection.disconnect()
        }
    }

    private fun readStream(connection: HttpURLConnection, onDelta: (String) -> Unit): Completion {
        val reader = SseReader(connection.inputStream)
        val text = StringBuilder()
        var finish: String? = null
        while (true) {
            val event = reader.next() ?: break
            val data = event.data.trim()
            if (data == "[DONE]") break
            if (data.isEmpty()) continue
            val chunk = Json.parseObject(data) ?: continue
            chunk.obj("error")?.let { error ->
                throw AgentException(error.str("message") ?: "The agent reported an error.", AgentException.Reason.Server)
            }
            chunk.str("error")?.let { throw AgentException(it, AgentException.Reason.Server) }
            val choice = chunk.list("choices")?.firstOrNull() as? Map<*, *> ?: continue
            @Suppress("UNCHECKED_CAST")
            val delta = (choice["delta"] ?: choice["message"]) as? Map<String, Any?>
            val piece = delta?.str("content")
            if (!piece.isNullOrEmpty()) {
                text.append(piece)
                onDelta(piece)
            }
            (choice["finish_reason"] as? String)?.let { finish = it }
        }
        return Completion(text.toString(), finish)
    }

    private fun readWhole(connection: HttpURLConnection, host: String, onDelta: (String) -> Unit): Completion {
        val raw = connection.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        val body = Json.parseObject(raw)
            ?: throw AgentException("$host answered with something that isn't a chat reply.", AgentException.Reason.Protocol)
        body.obj("error")?.let { throw AgentException(it.str("message") ?: "The agent reported an error.", AgentException.Reason.Server) }
        val choice = body.list("choices")?.firstOrNull() as? Map<*, *>
            ?: throw AgentException("$host answered without a reply.", AgentException.Reason.Protocol)
        @Suppress("UNCHECKED_CAST")
        val content = ((choice["message"] as? Map<String, Any?>)?.str("content")).orEmpty()
        if (content.isNotEmpty()) onDelta(content)
        return Completion(content, choice["finish_reason"] as? String)
    }
}
