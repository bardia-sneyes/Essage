package com.essage.core.agents

import com.essage.core.agents.net.AgentException
import com.essage.core.agents.net.ChannelClient
import com.essage.core.agents.net.ChannelEvent
import com.essage.core.agents.net.Json
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class ChannelClientTest {
    @Test
    fun talksTheBridgeProtocol() = runBlocking {
        FakeServer { request, exchange ->
            when (request.path) {
                "/v1/info" -> exchange.reply(200, """{"protocol":1,"kind":"claude-code","name":"Claude Code","session":"essage"}""")
                "/v1/messages", "/v1/permissions" -> exchange.reply(200, """{"accepted":true,"seq":3}""")
                "/v1/events" -> {
                    exchange.startStream()
                    exchange.sse("""{"seq":3,"type":"ack","id":"m1","ts":1}""", id = "3", event = "ack")
                    exchange.sse("""{"seq":4,"type":"status","state":"working","ts":1}""", id = "4", event = "status")
                    exchange.sse("""{"seq":5,"type":"permission","request_id":"abcde","tool_name":"Bash","description":"List files","input_preview":"{\"command\":\"ls\"}","ts":2}""", id = "5", event = "permission")
                    exchange.sse("""{"seq":6,"type":"reply","id":"r1","text":"**Done**","ts":3}""", id = "6", event = "reply")
                    exchange.sse("""{"seq":7,"type":"surprise","ts":3}""", id = "7", event = "surprise")
                }
                else -> exchange.reply(404, "{}")
            }
        }.use { server ->
            val client = ChannelClient(server.baseUrl, "tok", allowLocal = true)
            assertEquals("essage", client.info().session)
            client.send("m1", "hello")
            client.decide("abcde", allow = true)
            val events = ArrayList<ChannelEvent>()
            client.listen(after = 2) { events += it }
            assertEquals(
                listOf(
                    ChannelEvent.Ack(3, "m1"),
                    ChannelEvent.Status(4, working = true),
                    ChannelEvent.Permission(5, "abcde", "Bash", "List files", "{\"command\":\"ls\"}", 2),
                    ChannelEvent.Reply(6, "r1", "**Done**", 3),
                    ChannelEvent.Other(7, "surprise"),
                ),
                events,
            )
            val sent = server.requests.first { it.path == "/v1/messages" }
            assertEquals(mapOf("id" to "m1", "text" to "hello"), Json.parse(sent.body))
            assertEquals("Bearer tok", sent.headers["authorization"])
            assertEquals(mapOf("request_id" to "abcde", "behavior" to "allow"), Json.parse(server.requests.first { it.path == "/v1/permissions" }.body))
            assertEquals("after=2", server.requests.first { it.path == "/v1/events" }.query)
        }
    }

    @Test
    fun spotsAServerThatIsNotTheBridge() = runBlocking {
        FakeServer { _, exchange -> exchange.reply(200, """{"kind":"something-else"}""") }.use { server ->
            try {
                ChannelClient(server.baseUrl, null, allowLocal = true).info()
                fail()
            } catch (e: AgentException) {
                assertEquals(AgentException.Reason.Protocol, e.reason)
            }
        }
    }
}
