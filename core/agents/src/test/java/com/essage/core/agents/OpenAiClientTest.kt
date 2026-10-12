package com.essage.core.agents

import com.essage.core.agents.net.AgentException
import com.essage.core.agents.net.ChatTurn
import com.essage.core.agents.net.Json
import com.essage.core.agents.net.OpenAiClient
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class OpenAiClientTest {
    private fun chunk(text: String) = Json.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to text)))))

    @Test
    fun streamsDeltasWithAuthModelAndHistory() = runBlocking {
        FakeServer { request, exchange ->
            assertEquals("/v1/chat/completions", request.path)
            exchange.startStream()
            exchange.sse(chunk("Hel"))
            exchange.sse(chunk("lo"))
            exchange.sse(Json.write(mapOf("choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "stop")))))
            exchange.sse("[DONE]")
        }.use { server ->
            val pieces = ArrayList<String>()
            val result = OpenAiClient(server.baseUrl, "sekret", allowLocal = true)
                .complete("llama3", listOf(ChatTurn("system", "Be brief"), ChatTurn("user", "Hi")), user = "essage:1") { pieces += it }
            assertEquals(listOf("Hel", "lo"), pieces)
            assertEquals("Hello", result.text)
            assertEquals("stop", result.finishReason)
            val sent = server.requests.single()
            assertEquals("Bearer sekret", sent.headers["authorization"])
            val body = Json.parseObject(sent.body)!!
            assertEquals("llama3", body["model"])
            assertEquals(true, body["stream"])
            assertEquals("essage:1", body["user"])
            assertEquals(
                listOf(mapOf("role" to "system", "content" to "Be brief"), mapOf("role" to "user", "content" to "Hi")),
                body["messages"],
            )
        }
    }

    @Test
    fun acceptsANonStreamingAnswer() = runBlocking {
        FakeServer { _, exchange ->
            exchange.reply(200, """{"choices":[{"message":{"role":"assistant","content":"Whole reply"},"finish_reason":"stop"}]}""")
        }.use { server ->
            val result = OpenAiClient(server.baseUrl, null, allowLocal = true).complete("", listOf(ChatTurn("user", "Hi"))) {}
            assertEquals("Whole reply", result.text)
        }
    }

    @Test
    fun explainsErrors() = runBlocking {
        FakeServer { request, exchange ->
            when (request.path) {
                "/v1/models" -> exchange.reply(401, """{"error":{"message":"bad key"}}""")
                else -> exchange.reply(500, """{"error":{"message":"model not loaded"}}""")
            }
        }.use { server ->
            val client = OpenAiClient(server.baseUrl, "x", allowLocal = true)
            try {
                client.models()
                fail()
            } catch (e: AgentException) {
                assertEquals(AgentException.Reason.Auth, e.reason)
                assertTrue(e.message!!.contains("refused the token"))
            }
            try {
                client.complete("m", listOf(ChatTurn("user", "Hi"))) {}
                fail()
            } catch (e: AgentException) {
                assertEquals(AgentException.Reason.Server, e.reason)
                assertTrue(e.message, e.message!!.contains("model not loaded"))
            }
        }
    }

    @Test
    fun streamedErrorIsReported() = runBlocking {
        FakeServer { _, exchange ->
            exchange.startStream()
            exchange.sse(chunk("Par"))
            exchange.sse("""{"error":{"message":"context too long"}}""")
            exchange.sse("[DONE]")
        }.use { server ->
            try {
                OpenAiClient(server.baseUrl, null, allowLocal = true).complete("m", listOf(ChatTurn("user", "Hi"))) {}
                fail()
            } catch (e: AgentException) {
                assertEquals("context too long", e.message)
            }
        }
    }

    @Test
    fun listsModels() = runBlocking {
        FakeServer { _, exchange -> exchange.reply(200, """{"data":[{"id":"llama3"},{"id":"qwen"}]}""") }.use { server ->
            assertEquals(listOf("llama3", "qwen"), OpenAiClient(server.baseUrl, null, allowLocal = true).models())
        }
    }

    @Test
    fun refusesHostsOffTheTailnet() = runBlocking {
        FakeServer { _, exchange -> exchange.reply(200, "{}") }.use { server ->
            try {
                OpenAiClient(server.baseUrl, null, allowLocal = false).models()
                fail()
            } catch (e: AgentException) {
                assertEquals(AgentException.Reason.NotTailnet, e.reason)
            }
            assertTrue("Nothing may be sent off the tailnet", server.requests.isEmpty())
        }
    }

    @Test
    fun cancellingDropsTheStream() = runBlocking {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        FakeServer { _, exchange ->
            exchange.startStream()
            exchange.sse(chunk("first"))
            started.countDown()
            release.await(10, TimeUnit.SECONDS)
        }.use { server ->
            val job = async(kotlinx.coroutines.Dispatchers.IO) {
                OpenAiClient(server.baseUrl, null, allowLocal = true).complete("m", listOf(ChatTurn("user", "Hi"))) {}
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            job.cancel()
            // On the phone, dropping the connection ends the read at once; the desktop JDK only
            // notices when the server stops, so let it stop.
            release.countDown()
            withTimeout(5_000) { job.join() }
            assertTrue(job.isCancelled)
        }
    }
}
