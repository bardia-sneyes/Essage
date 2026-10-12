package com.essage.core.agents

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Against real servers, when they are running (skipped otherwise):
 * ESSAGE_LIVE_BRIDGE=http://127.0.0.1:8790 with ESSAGE_LIVE_BRIDGE_TOKEN, a real essage-channel
 * bridge driven by an MCP client playing Claude Code; ESSAGE_LIVE_OPENAI=http://127.0.0.1:11434
 * with ESSAGE_LIVE_OPENAI_KEY, any OpenAI-compatible server.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LiveAgentsTest {
    private lateinit var store: AgentStore
    private lateinit var scope: CoroutineScope
    private lateinit var hub: AgentHub

    @Before
    fun setUp() {
        store = AgentStore(RuntimeEnvironment.getApplication(), PlainBox(), name = null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        hub = AgentHub(store, scope, allowLocal = true)
    }

    @After
    fun tearDown() = scope.cancel()

    private fun eventually(what: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20_000
        while (!check()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for $what: ${dump()}")
            Thread.sleep(50)
        }
    }

    private fun dump() = store.readAgents().joinToString { a -> store.readMessages(a.id).joinToString { "${it.role}/${it.state}:${it.text.take(40)}" } }

    @Test
    fun claudeCodeBridge() {
        val url = System.getenv("ESSAGE_LIVE_BRIDGE")
        assumeTrue(url != null)
        val token = System.getenv("ESSAGE_LIVE_BRIDGE_TOKEN")
        val probe = runBlocking { hub.probe(AgentKind.ClaudeCode, url!!, token) }
        assertTrue(probe.toString(), probe is ProbeResult.Ok)
        val id = store.add(AgentDraft("Claude Code", AgentKind.ClaudeCode, url!!), token)
        hub.setListening(true)
        eventually("online") { hub.links.value[id] == LinkState.Online }

        // The fake Claude asks for permission on the first message.
        hub.send(id, "list my projects")
        eventually("permission prompt") { store.readMessages(id).any { it.role == Role.Permission } }
        val ask = store.readMessages(id).first { it.role == Role.Permission }.permission!!
        assertEquals("Bash", ask.toolName)
        hub.decide(id, ask.requestId, allow = true)
        eventually("reply after allow") { store.readMessages(id).any { it.role == Role.Assistant && it.text.contains("Permission allow") } }

        hub.send(id, "thanks")
        eventually("second reply") { store.readMessages(id).any { it.role == Role.Assistant && it.text.contains("**thanks**") } }
        val messages = store.readMessages(id)
        assertTrue(dump(), messages.filter { it.role == Role.User }.all { it.state == MessageState.Done })
        assertEquals(Decision.Allow, messages.first { it.role == Role.Permission }.permission!!.decision)
    }

    @Test
    fun openAiServer() {
        val url = System.getenv("ESSAGE_LIVE_OPENAI")
        assumeTrue(url != null)
        val key = System.getenv("ESSAGE_LIVE_OPENAI_KEY")
        val probe = runBlocking { hub.probe(AgentKind.OpenAi, url!!, key) }
        assertTrue(probe.toString(), probe is ProbeResult.Ok && probe.models.isNotEmpty())
        val model = (probe as ProbeResult.Ok).models.first()
        val id = store.add(AgentDraft("Llama", AgentKind.OpenAi, url!!, model = model), key)
        hub.send(id, "hello")
        eventually("first reply") { store.readMessages(id).any { it.role == Role.Assistant && it.state == MessageState.Done } }
        hub.send(id, "again")
        eventually("second reply") { store.readMessages(id).count { it.role == Role.Assistant && it.state == MessageState.Done } == 2 }
        println(dump())
    }
}
