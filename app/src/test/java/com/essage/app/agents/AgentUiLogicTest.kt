package com.essage.app.agents

import com.essage.app.inbox.InboxRows
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.AgentMessage
import com.essage.core.agents.AgentThread
import com.essage.core.agents.MessageState
import com.essage.core.agents.PermissionRequest
import com.essage.core.agents.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentUiLogicTest {
    private val agent = Agent(id = 7, name = "Muse", kind = AgentKind.OpenClaw, baseUrl = "https://box.tail1.ts.net:18789", createdAt = 0)

    private fun message(id: Long, role: Role, at: Long, text: String = "hi", state: MessageState = MessageState.Done) =
        AgentMessage(id = id, agentId = 7, role = role, text = text, state = state, createdAt = at)

    @Test
    fun defaultPortIsAddedOnlyWhenMissing() {
        assertEquals("http://100.1.2.3:11434", withDefaultPort("http://100.1.2.3", AgentKind.OpenAi))
        assertEquals("http://box:8790", withDefaultPort("http://box", AgentKind.ClaudeCode))
        assertEquals("http://box:9000", withDefaultPort("http://box:9000", AgentKind.ClaudeCode))
        assertEquals("http://[fd7a:115c:a1e0::1]:18789", withDefaultPort("http://[fd7a:115c:a1e0::1]", AgentKind.OpenClaw))
        assertEquals("http://[fd7a:115c:a1e0::1]:1", withDefaultPort("http://[fd7a:115c:a1e0::1]:1", AgentKind.OpenClaw))
        // tailscale serve: https on 443 needs no port.
        assertEquals("https://box.tail1.ts.net", withDefaultPort("https://box.tail1.ts.net", AgentKind.OpenClaw))
    }

    @Test
    fun entriesAreNewestFirstWithDaysRunsAndTyping() {
        val base = 1_700_000_000_000L
        val entries = AgentEntries.build(
            listOf(
                message(1, Role.User, base),
                message(2, Role.User, base + 1_000),
                message(3, Role.Assistant, base + 2_000),
            ),
            typing = true,
        )
        assertEquals(AgentEntry.Typing, entries.first())
        assertTrue(entries.last() is AgentEntry.Day)
        val bubbles = entries.filterIsInstance<AgentEntry.Bubble>().reversed()
        assertEquals(listOf(true, false, true), bubbles.map { it.startsRun })
        assertEquals(listOf(false, true, true), bubbles.map { it.endsRun })
    }

    @Test
    fun inboxPreviewSaysWhatHappened() {
        val english = PreviewText(
            writing = "Writing…",
            sayHello = { "Say hello to $it" },
            aTool = "a tool",
            wantsToUse = { "Wants to use $it" },
            askedToUse = { "Asked to use $it" },
            notSent = { "Not sent: $it" },
            you = { "You: $it" },
            didntAnswer = "Didn't answer. Tap to try again.",
        )
        fun previewOf(thread: AgentThread) = previewOf(thread, english)
        fun thread(last: AgentMessage?, busy: Boolean = false) = AgentThread(agent, last, unread = 0, busy = busy)
        assertEquals("Writing…", previewOf(thread(message(1, Role.User, 0), busy = true)))
        assertEquals("Say hello to Muse", previewOf(thread(null)))
        assertEquals("You: see you", previewOf(thread(message(1, Role.User, 0, "see\nyou"))))
        assertEquals("Bold and code", previewOf(thread(message(1, Role.Assistant, 0, "**Bold** and `code`"))))
        val ask = message(1, Role.Permission, 0).copy(permission = PermissionRequest("r", "Bash", "Run", "ls"))
        assertEquals("Wants to use Bash", previewOf(thread(ask)))
    }

    @Test
    fun agentsSlotIntoTheTimelineByTime() {
        fun at(time: Long) = AgentThread(agent.copy(id = time), message(time, Role.Assistant, time), unread = 0)
        val runs = InboxRows.merge(emptyList(), listOf(at(1), at(3), at(2)))
        assertEquals(listOf(3L, 2L, 1L), runs.map { (it as InboxRows.Run.Agent).thread.agent.id })
        assertEquals(emptyList<InboxRows.Run>(), InboxRows.merge(emptyList(), emptyList()))
    }
}
