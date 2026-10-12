package com.essage.core.agents

import com.essage.core.agents.net.SseEvent
import com.essage.core.agents.net.SseReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseReaderTest {
    private fun read(text: String): List<SseEvent> {
        val reader = SseReader(text.byteInputStream())
        return generateSequence { reader.next() }.toList()
    }

    @Test
    fun parsesEventsCommentsAndMultilineData() {
        val events = read(
            ": ping\n\n" +
                "id: 7\nevent: reply\ndata: {\"a\":1}\n\n" +
                "data: line one\ndata:line two\n\n" +
                "data: no trailing blank line",
        )
        assertEquals(
            listOf(
                SseEvent("reply", "{\"a\":1}", "7"),
                // The id carries over to later events, as the spec says.
                SseEvent("message", "line one\nline two", "7"),
            ),
            events,
        )
    }

    @Test
    fun endsCleanly() {
        val reader = SseReader("".byteInputStream())
        assertNull(reader.next())
    }

    @Test
    fun handlesCrLf() {
        assertEquals(listOf(SseEvent("message", "x", null)), read("data: x\r\n\r\n"))
    }
}
