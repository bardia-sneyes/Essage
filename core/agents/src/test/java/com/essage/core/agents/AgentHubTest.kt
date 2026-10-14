package com.essage.core.agents

import kotlinx.coroutines.flow.first
import org.robolectric.RuntimeEnvironment
import com.essage.core.agents.net.Json
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Tokens in the clear: the Keystore isn't there off-device. */
class PlainBox : SecretBox {
    override fun seal(plain: String) = plain.reversed().toByteArray()
    override fun open(sealed: ByteArray) = String(sealed).reversed()
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AgentHubTest {
    private lateinit var store: AgentStore
    private lateinit var scope: CoroutineScope
    private lateinit var hub: AgentHub
    private val replies = CopyOnWriteArrayList<AgentMessage>()
    private val prompts = CopyOnWriteArrayList<AgentMessage>()

    @Before
    fun setUp() {
        store = AgentStore(RuntimeEnvironment.getApplication(), PlainBox(), name = null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        hub = AgentHub(store, scope, allowLocal = true)
        hub.events = object : AgentEvents {
            override fun onReply(agent: Agent, message: AgentMessage) {
                replies += message
            }

            override fun onPermission(agent: Agent, message: AgentMessage) {
                prompts += message
            }
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun eventually(what: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!check()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for $what")
            Thread.sleep(20)
        }
    }

    private fun openAiServer(answer: (List<Map<String, Any?>>) -> String) = FakeServer { request, exchange ->
        @Suppress("UNCHECKED_CAST")
        val turns = Json.parseObject(request.body)!!["messages"] as List<Map<String, Any?>>
        exchange.startStream()
        answer(turns).chunked(4).forEach { piece ->
            exchange.sse(Json.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to piece))))))
        }
        exchange.sse("[DONE]")
    }

    @Test
    fun openAiChatSendsHistoryAndStoresTheReply() {
        openAiServer { turns -> "You said: " + turns.last()["content"] }.use { server ->
            val id = store.add(AgentDraft("Llama", AgentKind.OpenAi, server.baseUrl, "llama3", "Be brief"), "tok")
            hub.send(id, "first")
            eventually("first reply") { store.readMessages(id).any { it.role == Role.Assistant && it.state == MessageState.Done } }
            hub.send(id, "second")
            eventually("second reply") { store.readMessages(id).count { it.role == Role.Assistant && it.state == MessageState.Done } == 2 }

            val chat = store.readMessages(id)
            assertEquals(listOf("first", "You said: first", "second", "You said: second"), chat.map { it.text })
            // The reply is stored as done just before it is announced.
            eventually("both replies announced") { replies.size == 2 }
            @Suppress("UNCHECKED_CAST")
            val lastTurns = Json.parseObject(server.requests.last().body)!!["messages"] as List<Map<String, Any?>>
            assertEquals(listOf("system", "user", "assistant", "user"), lastTurns.map { it["role"] })
            assertEquals("Be brief", lastTurns.first()["content"])
            assertEquals("Bearer tok", server.requests.last().headers["authorization"])
            assertTrue(hub.streaming.value.isEmpty())

            // A new session starts with no memory of the chat so far.
            hub.newSession(id)
            eventually("session divider") { store.readMessages(id).any { it.role == Role.SessionStart } }
            hub.send(id, "third")
            eventually("third reply") { store.readMessages(id).count { it.role == Role.Assistant && it.state == MessageState.Done } == 3 }
            @Suppress("UNCHECKED_CAST")
            val fresh = Json.parseObject(server.requests.last().body)!!["messages"] as List<Map<String, Any?>>
            assertEquals(listOf("system", "user"), fresh.map { it["role"] })
        }
    }

    @Test
    fun openClawSendsOnlyTheNewMessageInASession() {
        openAiServer { "ok" }.use { server ->
            val id = store.add(AgentDraft("Claw", AgentKind.OpenClaw, server.baseUrl, "openclaw/default"), null)
            hub.send(id, "one")
            eventually("reply") { store.readMessages(id).any { it.role == Role.Assistant && it.state == MessageState.Done } }
            hub.send(id, "two")
            eventually("reply 2") { store.readMessages(id).count { it.role == Role.Assistant && it.state == MessageState.Done } == 2 }
            val body = Json.parseObject(server.requests.last().body)!!
            assertEquals(listOf(mapOf("role" to "user", "content" to "two")), body["messages"])
            assertEquals("essage:" + store.agent(id)!!.sessionId, body["user"])
            assertEquals("openclaw/default", body["model"])
            assertNull(server.requests.last().headers["authorization"])
        }
    }

    @Test
    fun failedReplyCanBeRetried() {
        var fail = true
        FakeServer { _, exchange ->
            if (fail) {
                exchange.reply(503, """{"error":{"message":"model is loading"}}""")
            } else {
                exchange.startStream()
                exchange.sse(Json.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to "Back"))))))
                exchange.sse("[DONE]")
            }
        }.use { server ->
            val id = store.add(AgentDraft("Llama", AgentKind.OpenAi, server.baseUrl), null)
            hub.send(id, "hi")
            eventually("failure") { store.readMessages(id).any { it.state == MessageState.Failed } }
            val failed = store.readMessages(id).first { it.state == MessageState.Failed }
            assertTrue(failed.error!!, failed.error!!.contains("model is loading"))
            fail = false
            hub.retry(failed.id)
            eventually("retried reply") { store.readMessages(id).any { it.role == Role.Assistant && it.text == "Back" } }
            assertEquals(listOf(Role.User, Role.Assistant), store.readMessages(id).map { it.role })
        }
    }

    @Test
    fun aQuietBridgeIsOnlineAsSoonAsTheStreamOpens() {
        val release = java.util.concurrent.CountDownLatch(1)
        FakeServer { _, exchange ->
            exchange.startStream()
            release.await(15, TimeUnit.SECONDS)
        }.use { server ->
            val id = store.add(AgentDraft("Claude", AgentKind.ClaudeCode, server.baseUrl), "tok")
            hub.setListening(true)
            eventually("online without any event") { hub.links.value[id] == LinkState.Online }
            hub.setListening(false)
            release.countDown()
        }
    }

    @Test
    fun claudeCodeRepliesAndPromptsComeOverTheEventStream() {
        val events = LinkedBlockingQueue<String>()
        var seq = 0L
        val verdicts = CopyOnWriteArrayList<String>()
        FakeServer { request, exchange ->
            when (request.path) {
                "/v1/messages" -> {
                    val id = Json.parseObject(request.body)!!["id"]
                    seq++
                    events += """{"seq":$seq,"type":"ack","id":"$id","ts":1}"""
                    seq++
                    events += """{"seq":$seq,"type":"permission","request_id":"abcde","tool_name":"Bash","description":"Run the tests","input_preview":"npm test","ts":2}"""
                    exchange.reply(200, """{"accepted":true,"seq":$seq}""")
                }
                "/v1/permissions" -> {
                    verdicts += request.body
                    seq++
                    events += """{"seq":$seq,"type":"reply","id":"r1","text":"Tests pass.","ts":3}"""
                    exchange.reply(200, """{"ok":true}""")
                }
                "/v1/events" -> {
                    exchange.startStream()
                    // Replay what came before the cursor, like the bridge does after a reconnect.
                    exchange.sse("""{"seq":0,"type":"status","state":"idle","ts":0}""")
                    while (true) {
                        val next = events.poll(30, TimeUnit.SECONDS) ?: break
                        exchange.sse(next)
                    }
                }
                else -> exchange.reply(404, "{}")
            }
        }.use { server ->
            val id = store.add(AgentDraft("Claude", AgentKind.ClaudeCode, server.baseUrl), "tok")
            hub.setListening(true)
            eventually("online") { hub.links.value[id] == LinkState.Online }
            hub.send(id, "run the tests")
            eventually("prompt") { prompts.isNotEmpty() }
            val prompt = store.readMessages(id).first { it.role == Role.Permission }
            assertEquals("Bash", prompt.permission!!.toolName)
            assertEquals(MessageState.Done, store.readMessages(id).first { it.role == Role.User }.state)

            hub.decide(id, "abcde", allow = true)
            eventually("reply") { replies.isNotEmpty() }
            assertEquals(listOf(mapOf("request_id" to "abcde", "behavior" to "allow")), verdicts.map { Json.parse(it) })
            assertEquals(Decision.Allow, store.readMessages(id).first { it.role == Role.Permission }.permission!!.decision)
            assertEquals("Tests pass.", store.readMessages(id).last().text)
            eventually("cursor") { store.agent(id)!!.eventCursor == 3L }

            // The same reply replayed after a reconnect is not stored twice.
            assertNull(store.insertOnce(id, Role.Assistant, "Tests pass.", "r1"))
            hub.setListening(false)
        }
    }

    @Test
    fun unreadCountsFollowReadMarker() = runBlocking {
        val id = store.add(AgentDraft("Llama", AgentKind.OpenAi, "http://127.0.0.1:1"), null)
        store.insert(id, Role.User, "hi", MessageState.Done)
        store.insert(id, Role.Assistant, "hello", MessageState.Done)
        store.insert(id, Role.Assistant, "there", MessageState.Done)
        val threads = store.readAgents().map { it.id }
        assertEquals(listOf(id), threads)
        val before = store.threads().first().single()
        assertEquals(2, before.unread)
        assertEquals("there", before.last!!.text)
        store.markRead(id)
        assertEquals(0, store.threads().first().single().unread)
    }
}
