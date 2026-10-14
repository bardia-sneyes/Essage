package com.essage.core.agents

import com.essage.core.agents.net.ChatTurn
import com.essage.core.agents.net.OpenAiClient
import com.essage.core.agents.net.OpenCodeClient
import com.essage.core.agents.net.OpenCodePermission
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/**
 * Against real agent servers on this machine, answering with a fake model that replies
 * `Echo: <message>` and runs a tool for `RUNTOOL:<command>`. Runs only when ESSAGE_REAL_AGENTS
 * is `opencode1Port:password,opencode2Port:password,hermesPort:key,openclawPort:token`.
 */
class RealAgentsTest {
    private val servers = System.getenv("ESSAGE_REAL_AGENTS")?.split(',')?.map { it.substringBefore(':').toInt() to it.substringAfter(':') }

    private fun server(index: Int): Pair<String, String> {
        assumeTrue("ESSAGE_REAL_AGENTS not set", servers != null)
        val (port, secret) = servers!![index]
        return "http://127.0.0.1:$port" to secret
    }

    private fun openCodeTurn(index: Int, v2: Boolean) = runBlocking {
        val (url, password) = server(index)
        val client = OpenCodeClient(url, password, allowLocal = true)
        assertEquals(v2, client.info().v2)
        val session = client.createSession(v2, "Essage test")
        val seen = mutableListOf<String>()
        val reply = client.turn(v2, session, "hello from essage", "", onText = { seen += it }, onPermission = {})
        assertTrue(reply, reply.contains("Echo: hello from essage"))
        assertTrue(seen.isNotEmpty())

        // A tool question, answered from the phone; the turn then finishes.
        var asked: OpenCodePermission? = null
        val tooled = client.turn(v2, session, "RUNTOOL:echo essage-tool", "", onText = {}) { permission ->
            asked = permission
            runBlocking { client.answer(v2, session, permission.id, allow = true) }
        }
        assertTrue("no permission asked", asked != null)
        assertTrue(asked!!.preview, asked!!.preview.contains("echo essage-tool"))
        assertTrue(tooled, tooled.isNotBlank())
    }

    @Test
    fun openCodeV1() = openCodeTurn(0, v2 = false)

    @Test
    fun openCodeV2() = openCodeTurn(1, v2 = true)

    @Test
    fun hermesKeepsTheSessionByHeader() = runBlocking {
        val (url, key) = server(2)
        val client = OpenAiClient(url, key, allowLocal = true)
        assertTrue(client.models().contains("hermes-agent"))
        val session = "essage-" + UUID.randomUUID()
        val text = StringBuilder()
        client.complete("hermes-agent", listOf(ChatTurn("user", "first hermes message")), headers = mapOf("X-Hermes-Session-Id" to session)) { text.append(it) }
        assertTrue(text.toString(), text.contains("Echo: first hermes message"))
        val second = StringBuilder()
        client.complete("hermes-agent", listOf(ChatTurn("user", "second hermes message")), headers = mapOf("X-Hermes-Session-Id" to session)) { second.append(it) }
        assertTrue(second.toString(), second.contains("Echo: second hermes message"))
    }

    @Test
    fun openClawStreamsAReply() = runBlocking {
        val (url, token) = server(3)
        val client = OpenAiClient(url, token, allowLocal = true)
        assertTrue(client.models().contains("openclaw/default"))
        val text = StringBuilder()
        client.complete("openclaw/default", listOf(ChatTurn("user", "hello claw")), user = "essage:test") { text.append(it) }
        assertTrue(text.toString(), text.contains("Echo: hello claw"))
        assertFalse(text.isBlank())
    }
}
