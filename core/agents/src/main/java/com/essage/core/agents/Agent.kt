package com.essage.core.agents

/**
 * How Essage talks to an agent. Every kind is reached over Tailscale only (see [TailnetGuard]),
 * either at its own tailnet address or through Essage's SSH link to the computer it runs on.
 *
 * - [OpenAi]: any server with an OpenAI-style `POST /v1/chat/completions` (Ollama, LM Studio,
 *   llama.cpp, vLLM, LiteLLM). Stateless, so Essage sends the chat's history.
 * - [OpenClaw]: the OpenClaw gateway's OpenAI-compatible endpoint. The gateway keeps the agent's
 *   session, so Essage sends only the new message and names the session with `user`.
 * - [Hermes]: Hermes Agent's API server, OpenAI-compatible too; it keeps the session named by the
 *   `X-Hermes-Session-Id` header.
 * - [OpenCode]: an `opencode serve` server. Replies stream on its event stream and its tool
 *   permission questions come with them.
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
    Hermes("Hermes", "Hermes", 8642, "hermes-agent"),
    OpenCode("OpenCode", "OpenCode", 4096, ""),
    ClaudeCode("Claude Code", "Claude Code", 8790, ""),
    ;

    /** Takes a model name; Claude Code and Hermes are whatever they are set up to run. */
    val usesModel: Boolean get() = this == OpenAi || this == OpenClaw || this == OpenCode

    /** Replies stream back on the request that asked; Claude Code's arrive on a separate event stream. */
    val isRequestResponse: Boolean get() = this != ClaudeCode

    /** The server keeps the conversation, so Essage sends only the new message. */
    val keepsSession: Boolean get() = this == OpenClaw || this == Hermes || this == OpenCode || this == ClaudeCode

    /** Asks before running tools, and the answer is given from the chat. */
    val asksPermission: Boolean get() = this == ClaudeCode || this == OpenCode

    /** Works on files on its computer (a coding agent) rather than only chatting. */
    val isCodingAgent: Boolean get() = this == ClaudeCode || this == OpenCode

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
    /** The computer it runs on, reached through Essage's SSH link to it; null for a tailnet address. */
    val computerId: Long? = null,
)

/**
 * A computer of the user's that Essage signed in to over Tailscale SSH and set agents up on.
 * Agents on it are reached through the SSH link, so they only need to listen on the computer itself.
 */
data class Computer(
    val id: Long = 0L,
    /** What the user calls it; the computer's own name at first. */
    val name: String,
    /** Its Tailscale address or MagicDNS name. */
    val host: String,
    val port: Int = 22,
    val user: String,
    /** The SSH host key seen at first sign-in (`type base64`); a different one is refused. */
    val hostKey: String = "",
    val signIn: SignIn = SignIn.Key,
    val os: String = "",
    val arch: String = "",
    val createdAt: Long = 0L,
) {
    enum class SignIn {
        /** Tailscale SSH lets the phone in by its tailnet identity. */
        Tailnet,

        /** Essage's own key, added to the account's authorized_keys at first sign-in. */
        Key,
    }
}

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
