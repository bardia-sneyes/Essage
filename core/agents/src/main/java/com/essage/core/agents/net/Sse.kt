package com.essage.core.agents.net

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/** One server-sent event. [event] defaults to "message", as in the browser's EventSource. */
data class SseEvent(val event: String, val data: String, val id: String?)

/**
 * Reads a `text/event-stream` (https://html.spec.whatwg.org/multipage/server-sent-events.html):
 * `field: value` lines, an empty line ends an event, lines starting with ':' are comments
 * (keep-alive pings). Blocking; close the stream from another thread to stop it.
 */
class SseReader(input: InputStream) {
    private val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))

    /** The last `id:` seen, which the spec says carries over to later events. */
    var lastEventId: String? = null
        private set

    /** The next event, or null once the stream ends. */
    fun next(): SseEvent? {
        var event: String? = null
        val data = StringBuilder()
        var hasData = false
        while (true) {
            val line = reader.readLine() ?: return null
            if (line.isEmpty()) {
                if (!hasData) {
                    // A block of only comments or ids dispatches nothing.
                    event = null
                    continue
                }
                return SseEvent(event ?: "message", data.toString(), lastEventId)
            }
            if (line.startsWith(":")) continue
            val colon = line.indexOf(':')
            val field = if (colon < 0) line else line.substring(0, colon)
            var value = if (colon < 0) "" else line.substring(colon + 1)
            if (value.startsWith(" ")) value = value.substring(1)
            when (field) {
                "event" -> event = value
                "data" -> {
                    if (hasData) data.append('\n')
                    data.append(value)
                    hasData = true
                }
                "id" -> if ('\u0000' !in value) lastEventId = value
                // "retry" and unknown fields are ignored.
            }
        }
    }

    fun close() = reader.close()
}
