package com.essage.core.agents

import com.essage.core.agents.net.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonTest {
    @Test
    fun roundTrips() {
        val value = mapOf(
            "s" to "line\n\"quoted\" \\ tab\t é 😀",
            "n" to 42L,
            "d" to 1.5,
            "b" to true,
            "z" to null,
            "l" to listOf(1L, "two", listOf<Any?>(), mapOf<String, Any?>()),
        )
        assertEquals(value, Json.parse(Json.write(value)))
    }

    @Test
    fun readsEscapesAndNumbers() {
        val parsed = Json.parseObject("""{"a":"é\n\/","b":-3,"c":2e3,"d":[ ]}""")!!
        assertEquals("é\n/", parsed["a"])
        assertEquals(-3L, parsed["b"])
        assertEquals(2000.0, parsed["c"])
        assertEquals(emptyList<Any?>(), parsed["d"])
    }

    @Test
    fun rejectsGarbage() {
        assertNull(Json.parseObject("{oops"))
        assertNull(Json.parseObject("[1,2]"))
        assertNull(Json.parseObject("{} trailing"))
    }
}
