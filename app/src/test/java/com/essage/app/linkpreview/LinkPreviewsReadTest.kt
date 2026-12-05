package com.essage.app.linkpreview

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPreviewsReadTest {
    private val later get() = System.nanoTime() + 10_000_000_000L

    @Test
    fun readsEverythingUnderTheCap() {
        val data = ByteArray(100) { it.toByte() }
        assertArrayEquals(data, LinkPreviews.readAtMost(ByteArrayInputStream(data), 100, later, allowTruncated = false))
    }

    @Test
    fun cutsAtTheCapWhenAllowed() {
        val data = ByteArray(100) { it.toByte() }
        assertArrayEquals(data.copyOf(40), LinkPreviews.readAtMost(ByteArrayInputStream(data), 40, later, allowTruncated = true))
    }

    @Test
    fun refusesAnOverCapBodyWhenTruncationIsNotAllowed() {
        val data = ByteArray(100)
        assertNull(LinkPreviews.readAtMost(ByteArrayInputStream(data), 99, later, allowTruncated = false))
    }

    @Test(expected = IOException::class)
    fun givesUpAfterTheDeadline() {
        LinkPreviews.readAtMost(ByteArrayInputStream(ByteArray(10)), 100, System.nanoTime() - 1, allowTruncated = true)
    }
}
