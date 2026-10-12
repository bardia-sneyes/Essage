package com.essage.core.agents

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** A real HTTP server on 127.0.0.1 for client tests; [route] answers each request. */
class FakeServer(private val route: (Request, HttpExchange) -> Unit) : AutoCloseable {
    data class Request(val method: String, val path: String, val query: String?, val headers: Map<String, String>, val body: String)

    val requests = CopyOnWriteArrayList<Request>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/") { exchange ->
            val request = Request(
                method = exchange.requestMethod,
                path = exchange.requestURI.path,
                query = exchange.requestURI.rawQuery,
                headers = exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() },
                body = exchange.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            requests += request
            try {
                route(request, exchange)
            } catch (e: Exception) {
                // The client hung up mid-stream; nothing to do.
            } finally {
                exchange.close()
            }
        }
        start()
    }

    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}"

    override fun close() = server.stop(0)
}

fun HttpExchange.reply(status: Int, body: String, type: String = "application/json") {
    val bytes = body.toByteArray()
    responseHeaders.add("Content-Type", type)
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}

/** Starts an event stream; write events with [sse] and flush. */
fun HttpExchange.startStream() {
    responseHeaders.add("Content-Type", "text/event-stream")
    sendResponseHeaders(200, 0)
}

fun HttpExchange.sse(data: String, id: String? = null, event: String? = null) {
    val text = buildString {
        if (id != null) append("id: ").append(id).append('\n')
        if (event != null) append("event: ").append(event).append('\n')
        data.split('\n').forEach { append("data: ").append(it).append('\n') }
        append('\n')
    }
    responseBody.write(text.toByteArray())
    responseBody.flush()
}
