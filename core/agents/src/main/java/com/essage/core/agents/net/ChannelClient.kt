package com.essage.core.agents.net

import com.essage.core.agents.TailnetGuard
import java.io.IOException

/** One event from the Claude Code bridge (see tools/essage-channel/PROTOCOL.md). */
sealed interface ChannelEvent {
    val seq: Long

    /** Our message [id] reached Claude. */
    data class Ack(override val seq: Long, val id: String) : ChannelEvent

    data class Status(override val seq: Long, val working: Boolean) : ChannelEvent

    data class Reply(override val seq: Long, val id: String, val text: String, val ts: Long) : ChannelEvent

    data class Permission(
        override val seq: Long,
        val requestId: String,
        val toolName: String,
        val description: String,
        val inputPreview: String,
        val ts: Long,
    ) : ChannelEvent

    data class PermissionResolved(override val seq: Long, val requestId: String, val allow: Boolean) : ChannelEvent

    /** A type this version doesn't know; skipped, but its [seq] still moves the cursor. */
    data class Other(override val seq: Long, val type: String) : ChannelEvent
}

/** What `GET /v1/info` says about the session on the other end. */
data class ChannelInfo(val name: String, val session: String?)

/**
 * The Essage channel protocol: talks to tools/essage-channel, a Claude Code channel server, over
 * the tailnet. Messages go out with [send]; replies, status and permission prompts come back on
 * the event stream read by [listen].
 */
class ChannelClient(
    private val baseUrl: String,
    private val token: String?,
    private val allowLocal: Boolean = false,
) {
    suspend fun info(): ChannelInfo = cancellableIo { hook ->
        TailnetGuard.check(baseUrl, allowLocal)
        val body = AgentHttp.json("$baseUrl/v1/info", "GET", token, hook = hook) as? Map<*, *>
        val kind = body?.get("kind") as? String
        if (body == null || (kind != null && kind != "claude-code")) {
            throw AgentException("That address answers, but it isn't the Essage bridge.", AgentException.Reason.Protocol)
        }
        ChannelInfo(
            name = (body["name"] as? String).orEmpty().ifBlank { "Claude Code" },
            session = body["session"] as? String,
        )
    }

    suspend fun send(id: String, text: String) {
        cancellableIo { hook ->
            TailnetGuard.check(baseUrl, allowLocal)
            AgentHttp.json("$baseUrl/v1/messages", "POST", token, mapOf("id" to id, "text" to text), hook = hook)
        }
    }

    suspend fun decide(requestId: String, allow: Boolean) {
        cancellableIo { hook ->
            TailnetGuard.check(baseUrl, allowLocal)
            AgentHttp.json(
                "$baseUrl/v1/permissions",
                "POST",
                token,
                mapOf("request_id" to requestId, "behavior" to if (allow) "allow" else "deny"),
                hook = hook,
            )
        }
    }

    /**
     * Reads the event stream from just after [after] and hands each event to [onEvent] until the
     * server closes it (returns normally) or the connection fails (throws). Cancelling the
     * coroutine drops the connection.
     */
    /** [onOpen] runs once the bridge has accepted the stream, before any event (a quiet bridge sends none). */
    suspend fun listen(after: Long, onOpen: () -> Unit = {}, onEvent: (ChannelEvent) -> Unit) {
        cancellableIo { hook ->
            TailnetGuard.check(baseUrl, allowLocal)
            val connection = AgentHttp.open(
                url = "$baseUrl/v1/events?after=$after",
                method = "GET",
                token = token,
                accept = "text/event-stream",
                // The bridge pings every 15 s; silence for this long means the link is dead.
                readTimeoutMs = 45_000,
                headers = mapOf("Last-Event-ID" to after.toString()),
                hook = hook,
            )
            val host = connection.url.host
            try {
                onOpen()
                val reader = SseReader(connection.inputStream)
                while (true) {
                    val event = reader.next() ?: break
                    parse(event)?.let(onEvent)
                }
            } catch (e: IOException) {
                if (!hook.isCancelled) throw AgentHttp.describe(e, host)
            } finally {
                connection.disconnect()
            }
        }
    }

    companion object {
        internal fun parse(event: SseEvent): ChannelEvent? {
            val data = Json.parseObject(event.data) ?: return null
            val seq = data.long("seq") ?: event.id?.toLongOrNull() ?: return null
            val type = data.str("type") ?: event.event
            val ts = data.long("ts") ?: System.currentTimeMillis()
            return when (type) {
                "ack" -> ChannelEvent.Ack(seq, data.str("id").orEmpty())
                "status" -> ChannelEvent.Status(seq, data.str("state") == "working")
                "reply" -> ChannelEvent.Reply(seq, data.str("id") ?: "reply-$seq", data.str("text").orEmpty(), ts)
                "permission" -> ChannelEvent.Permission(
                    seq = seq,
                    requestId = data.str("request_id") ?: return ChannelEvent.Other(seq, type),
                    toolName = data.str("tool_name").orEmpty(),
                    description = data.str("description").orEmpty(),
                    inputPreview = data.str("input_preview").orEmpty(),
                    ts = ts,
                )
                "permission_resolved" -> ChannelEvent.PermissionResolved(
                    seq,
                    data.str("request_id").orEmpty(),
                    data.str("behavior") == "allow",
                )
                else -> ChannelEvent.Other(seq, type)
            }
        }
    }
}
