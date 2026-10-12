package com.essage.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class ByteSizeTest {
    @Test
    fun bytes() {
        assertEquals("0 B", ByteSize.format(0))
        assertEquals("900 B", ByteSize.format(900))
    }

    @Test
    fun kilobytesRoundToNearest() {
        assertEquals("1 KB", ByteSize.format(1024))
        assertEquals("120 KB", ByteSize.format(120 * 1024 + 100))
        assertEquals("2 KB", ByteSize.format(1536))
    }

    @Test
    fun neverShows1024Kb() {
        assertEquals("1023 KB", ByteSize.format(1024L * 1024 - 1))
    }

    @Test
    fun megabytesWithOneDecimal() {
        assertEquals("1.0 MB", ByteSize.format(1024L * 1024))
        assertEquals("1.5 MB", ByteSize.format(1024L * 1024 * 3 / 2))
    }

    @Test
    fun unknownSize() {
        assertEquals("?", ByteSize.format(-1))
    }
}
