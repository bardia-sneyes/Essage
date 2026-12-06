package com.essage.app.linkpreview

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LinkPreviewsCacheTest {
    @get:Rule val folder = TemporaryFolder()

    private val now = 1_000_000_000_000L
    private val day = 24L * 60 * 60 * 1000

    private fun file(name: String, bytes: Int, age: Long): File =
        File(folder.root, name).also {
            it.writeBytes(ByteArray(bytes))
            it.setLastModified(now - age)
        }

    @Test
    fun httpIsAskedOverHttps() {
        assertEquals("https://example.com/a?b=1#c", LinkPreviews.toHttps("http://example.com:80/a?b=1#c"))
        assertEquals("https://example.com:8080/a", LinkPreviews.toHttps("http://example.com:8080/a"))
        assertEquals("https://example.com/a", LinkPreviews.toHttps("https://example.com/a"))
        assertNull(LinkPreviews.toHttps("ftp://example.com/a"))
        assertNull(LinkPreviews.toHttps("not a url"))
    }

    @Test
    fun atomicWriteLeavesNoTempFile() {
        val target = File(folder.root, "k.json")
        LinkPreviews.writeAtomically(target, "one".toByteArray())
        LinkPreviews.writeAtomically(target, "two".toByteArray())
        assertEquals("two", target.readText())
        assertEquals(listOf("k.json"), folder.root.list()!!.toList())
    }

    @Test
    fun pruneRemovesExpiredEntriesWithBothFiles() {
        val old = file("a.json", 10, 8 * day)
        val oldImg = file("a.img", 10, 8 * day)
        val fresh = file("b.json", 10, day)
        LinkPreviews.pruneCache(folder.root, now, 7 * day, 1_000)
        assertFalse(old.exists())
        assertFalse(oldImg.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun pruneRemovesLeftoversButSparesFreshOnes() {
        val orphan = file("c.img", 10, day)
        val freshImg = file("d.img", 10, 1_000)
        val oldTemp = file("e.json.tmp", 10, day)
        val freshTemp = file("f.json.tmp", 10, 1_000)
        LinkPreviews.pruneCache(folder.root, now, 7 * day, 1_000)
        assertFalse(orphan.exists())
        assertTrue(freshImg.exists())
        assertFalse(oldTemp.exists())
        assertTrue(freshTemp.exists())
    }

    @Test
    fun pruneDropsLeastRecentlyUsedEntriesOverTheCap() {
        val oldest = file("a.json", 100, 3 * day)
        val oldestImg = file("a.img", 400, 3 * day)
        val middle = file("b.json", 100, 2 * day)
        val newest = file("c.json", 100, day)
        LinkPreviews.pruneCache(folder.root, now, 7 * day, 350)
        assertFalse(oldest.exists())
        assertFalse(oldestImg.exists())
        assertTrue(middle.exists())
        assertTrue(newest.exists())
    }
}
