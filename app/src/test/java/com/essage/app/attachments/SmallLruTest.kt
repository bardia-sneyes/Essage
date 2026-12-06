package com.essage.app.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmallLruTest {
    @Test
    fun dropsTheLeastRecentlyUsedEntry() {
        val lru = SmallLru<String, Int>(2)
        lru["a"] = 1
        lru["b"] = 2
        assertEquals(1, lru["a"]) // a is now the freshest
        lru["c"] = 3
        assertNull(lru["b"])
        assertEquals(1, lru["a"])
        assertEquals(3, lru["c"])
        assertEquals(2, lru.size)
    }
}
