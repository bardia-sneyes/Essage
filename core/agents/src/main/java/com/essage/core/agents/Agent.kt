package com.essage.core.agents

/**
 * How Essage talks to an agent. Every kind is reached over Tailscale only (see [TailnetGuard]).
 *
 * - [OpenAi]: any server with an OpenAI-style `POST /v1/chat/completions` (Ollama, LM Studio,
 *   LiteLLM, vLLM, most self-hosted agents). Stateless, so Essage sends the chat's history.
 * - [OpenClaw]: the OpenClaw gateway's OpenAI-compatible endpoint. The gateway keeps the agent's
 *   session, so Essage sends only the new message and names the session with `user`.
 * - [ClaudeCode]: a running Claude Code session, through the essage-channel bridge
 *   (tools/essage-channel). Replies arrive on their own over a server-sent event stream, and
 *   Claude Code's permission prompts come with them.
 */
enum class AgentKind(
    val label: String,
    /** What a new agent of this kind is called until the user names it. */
    val defaultName: String,
    /** The port its server usually listens on, for the address placeholder. */
    val defaultPort: Int,
    /** The `model` sent with each request; empty for kinds that don't use one. */
    val defaultModel: String,
) {
    OpenAi("OpenAI-compatible", "Assistant", 11434, ""),
    OpenClaw("OpenClaw", "OpenClaw", 18789, "openclaw/default"),
    ClaudeCode("Claude Code", "Claude Code", 8790, ""),
    ;

    /** Takes a model name (OpenAI-compatible and OpenClaw); Claude Code is whatever the session runs. */
    val usesModel: Boolean get() = this != ClaudeCode

    /** Replies stream back on the request that asked; Claude Code's arrive on a separate event stream. */
    val isRequestResponse: Boolean get() = this != ClaudeCode

    companion object {
        fun fromKey(key: String?): AgentKind = entries.firstOrNull { it.name == key } ?: OpenAi
    }
}

/** One agent the user added: a contact in the inbox that answers over the tailnet. */
data class Agent(
    val id: Long,
    val name: String,
    val kind: AgentKind,
    /** Scheme, host and port, e.g. `http://100.101.102.103:11434` or `https://box.tail1234.ts.net`. */
    val baseUrl: String,
    /** The `model` field for OpenAI-style kinds; ignored by Claude Code. */
    val model: String = "",
    /** Sent first in every request to stateless kinds; empty for none. */
    val systemPrompt: String = "",
    /** A bearer token is stored for this agent (the token itself lives in [AgentStore.token]). */
    val hasToken: Boolean = false,
    /** Changes when the user taps "New session": the agent starts with no memory of earlier messages. */
    val sessionId: String = "",
    /** Newest message the user has seen; later assistant messages count as unread. */
    val readUpTo: Long = 0L,
    /** Last event of the Claude Code stream Essage has seen, to resume after a disconnect. */
    val eventCursor: Long = 0L,
    val muted: Boolean = false,
    val pinned: Boolean = false,
    val createdAt: Long = 0L,
)

enum class Role { User, Assistant, Permission, SessionStart, Notice }

enum class MessageState {
    /** On its way to the agent (user) or being written (assistant). */
    Pending,
    Done,
    Failed,

    /** The user stopped a reply half way. */
    Stopped,
}

/** What the user answered to a Claude Code permission prompt. */
enum class Decision { Allow, Deny }

data class AgentMessage(
    val id: Long,
    val agentId: Long,
    val role: Role,
    val text: String,
    val state: MessageState = MessageState.Done,
    val createdAt: Long,
    /** The id the other side knows this message by (the bridge's reply id, or ours we sent). */
    val remoteId: String? = null,
    /** Why a message failed, in words for the user. */
    val error: String? = null,
    /** The session this message belongs to; history sent to stateless agents stops at a new one. */
    val sessionId: String = "",
    val permission: PermissionRequest? = null,
)

data class PermissionRequest(
    val requestId: String,
    val toolName: String,
    val description: String,
    val inputPreview: String,
    val decision: Decision? = null,
)

/** An agent with what its inbox row shows. */
data class AgentThread(
    val agent: Agent,
    val last: AgentMessage?,
    val unread: Int,
    /** A reply is being written right now (streaming, or Claude Code reported it is working). */
    val busy: Boolean = false,
) {
    val sortMillis: Long get() = last?.createdAt ?: agent.createdAt
}
