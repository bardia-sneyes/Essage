package com.essage.app.screenshots

import com.essage.app.agents.AgentEntries
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.Computer
import com.essage.core.agents.AgentMessage
import com.essage.core.agents.AgentThread
import com.essage.core.agents.Decision
import com.essage.core.agents.MessageState
import com.essage.core.agents.PermissionRequest
import com.essage.core.agents.Role

/** Agents and agent chats for the screenshot tests. */
object AgentFakes {
    private val now = Fakes.now
    private const val MINUTE = Fakes.MINUTE

    val claude = Agent(
        id = 1, name = "Claude Code", kind = AgentKind.ClaudeCode,
        baseUrl = "https://studio.tail1234.ts.net:8790", hasToken = true, createdAt = now - 3 * Fakes.DAY,
    )
    val muse = Agent(
        id = 2, name = "Muse", kind = AgentKind.OpenClaw,
        baseUrl = "https://studio.tail1234.ts.net:18789", model = "openclaw/default", hasToken = true, createdAt = now - 2 * Fakes.DAY,
    )
    val llama = Agent(
        id = 3, name = "Llama", kind = AgentKind.OpenAi,
        baseUrl = "http://100.101.102.103:11434", model = "llama3.2", createdAt = now - Fakes.DAY,
    )

    val studio = Computer(id = 1, name = "studio", host = "studio.tail1234.ts.net", user = "me", signIn = Computer.SignIn.Tailnet, os = "Darwin", arch = "arm64")

    val claudeOnStudio = claude.copy(id = 4, baseUrl = "http://127.0.0.1:8790", computerId = studio.id)
    val openCode = Agent(
        id = 5, name = "OpenCode", kind = AgentKind.OpenCode,
        baseUrl = "http://127.0.0.1:4196", hasToken = true, computerId = studio.id, createdAt = now - Fakes.DAY,
    )
    val hermes = Agent(
        id = 6, name = "Hermes", kind = AgentKind.Hermes,
        baseUrl = "http://127.0.0.1:8642", model = "hermes-agent", hasToken = true, computerId = studio.id, createdAt = now - Fakes.DAY,
    )

    private var nextId = 100L
    private fun msg(
        agent: Agent,
        role: Role,
        text: String,
        ago: Long,
        state: MessageState = MessageState.Done,
        error: String? = null,
        permission: PermissionRequest? = null,
    ) = AgentMessage(
        id = nextId++, agentId = agent.id, role = role, text = text, state = state,
        createdAt = now - ago, error = error, permission = permission,
    )

    private val reply = """
        |Done. The flaky test was a race in `SyncWorker`: two jobs could write the cursor at once.
        |
        |### What changed
        |- **SyncWorker** takes a lock before it reads the cursor
        |- The test waits for both jobs instead of sleeping
        |- [x] All 214 tests pass
        |
        |```kotlin
        |mutex.withLock {
        |    val cursor = store.cursor()
        |    store.save(cursor + batch.size)
        |}
        |```
        |Want me to open a PR?
    """.trimMargin()

    val claudeMessages: List<AgentMessage> = listOf(
        msg(claude, Role.User, "Can you find out why SyncWorkerTest fails on CI sometimes?", 42 * MINUTE),
        msg(
            claude, Role.Permission, "Run the test suite", 41 * MINUTE,
            permission = PermissionRequest("a1", "Bash", "Run the test suite", "./gradlew :sync:test --rerun", Decision.Allow),
        ),
        msg(claude, Role.Assistant, reply, 38 * MINUTE),
        msg(claude, Role.User, "Yes please, and push it to a branch", 3 * MINUTE),
        msg(
            claude, Role.Permission, "Push to a new branch", 2 * MINUTE,
            permission = PermissionRequest("b2", "Bash", "Create a branch and push the fix", "git switch -c fix/sync-race && git push -u origin fix/sync-race"),
        ),
    )

    val claudeEntries = AgentEntries.build(claudeMessages, typing = false)

    private val streamingReply = msg(llama, Role.Assistant, "", 0, state = MessageState.Pending)

    val llamaMessages: List<AgentMessage> = listOf(
        msg(llama, Role.User, "Give me three dinner ideas with chickpeas", 1 * MINUTE),
        streamingReply,
    )
    val llamaEntries = AgentEntries.build(llamaMessages, typing = false)
    val llamaStreaming = mapOf(
        streamingReply.id to "Here are three quick ones:\n\n1. **Chana masala** with rice, about 30 minutes\n2. **Crispy chickpea wraps** with yogurt sauce\n3. A warm",
    )

    val offlineMessages: List<AgentMessage> = listOf(
        msg(claude, Role.Assistant, "I'm here. What should we work on?", 20 * MINUTE),
        msg(claude, Role.User, "Check the deploy logs", 1 * MINUTE, state = MessageState.Failed, error = "Couldn't reach studio.tail1234.ts.net"),
    )
    val offlineEntries = AgentEntries.build(offlineMessages, typing = false)

    val waitingEntries = AgentEntries.build(
        listOf(msg(claude, Role.User, "Summarize today's commits", 10_000)),
        typing = true,
    )

    val threads = listOf(
        AgentThread(claude, claudeMessages.last(), unread = 1),
        AgentThread(muse, msg(muse, Role.Assistant, "Booked. Dinner with Sara is Friday at 8, and I added it to your calendar.", 95 * MINUTE), unread = 0),
        AgentThread(llama, llamaMessages.first(), unread = 0, busy = true),
    )
}
