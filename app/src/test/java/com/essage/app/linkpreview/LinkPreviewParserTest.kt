package com.essage.app.linkpreview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPreviewParserTest {
    @Test
    fun readsOpenGraph() {
        val html = """
            <html><head>
            <meta charset="utf-8">
            <title>Fallback</title>
            <meta property="og:title" content="Tom &amp; Jerry&#39;s &quot;Show&quot;">
            <meta content='A cat, a mouse &#x2014; chaos' property='og:description'>
            <meta property="og:image" content="/img/cover.jpg">
            <meta property="og:site_name" content="Cartoons">
            </head><body></body></html>
        """.trimIndent()
        val p = LinkPreviewParser.parse(html, "https://example.com/shows/tj")
        assertEquals("Tom & Jerry's \"Show\"", p.title)
        assertEquals("A cat, a mouse — chaos", p.description)
        assertEquals("https://example.com/img/cover.jpg", p.imageUrl)
        assertEquals("Cartoons", p.siteName)
    }

    @Test
    fun fallsBackToTitleAndDescription() {
        val html = "<head><TITLE>\n  Plain   page\n</TITLE><meta name=\"description\" content=\"Just text\"></head>"
        val p = LinkPreviewParser.parse(html, "https://example.org")
        assertEquals("Plain page", p.title)
        assertEquals("Just text", p.description)
        assertNull(p.imageUrl)
    }

    @Test
    fun emptyPageHasNoCard() {
        assertFalse(LinkPreviewParser.parse("<html><body>hi</body></html>", "https://x.y").hasContent)
    }

    @Test
    fun charsetFromMeta() {
        assertEquals("windows-1256", LinkPreviewParser.declaredCharset("<meta http-equiv=\"Content-Type\" content=\"text/html; charset=windows-1256\">"))
        assertEquals("utf-8", LinkPreviewParser.declaredCharset("<meta charset='utf-8'>"))
    }

    @Test
    fun ampersandEntitiesDecodeOnce() {
        assertEquals("&lt;", LinkPreviewParser.decode("&amp;lt;"))
    }

    @Test
    fun namedEntitiesDecode() {
        assertEquals("It\u2019s \u2013 caf\u00E9 \u2026 &unknown;", LinkPreviewParser.decode("It&rsquo;s &ndash; caf&eacute; &hellip; &unknown;"))
        val p = LinkPreviewParser.parse("<title>Rock &amp; Roll &mdash; Live</title>", "https://x.y")
        assertEquals("Rock & Roll \u2014 Live", p.title)
    }

    @Test
    fun rawGreaterThanInsideContentKeepsDescription() {
        val html = "<meta name=\"description\" content=\"a > b and c\"><meta property=\"og:title\" content=\"T\">"
        val p = LinkPreviewParser.parse(html, "https://x.y")
        assertEquals("a > b and c", p.description)
        assertEquals("T", p.title)
    }

    @Test
    fun unterminatedTagsParseInLinearTime() {
        val hostile = "<meta ".repeat(80_000) + "<title>" + "<meta name=\"a".repeat(20_000)
        val start = System.nanoTime()
        LinkPreviewParser.parse(hostile, "https://x.y")
        LinkPreviewParser.declaredCharset(hostile)
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 2_000)
    }

    @Test
    fun clipNeverSplitsASurrogatePair() {
        val clipped = LinkPreviewParser.clip("a" + "\uD83D\uDE00".repeat(10), 5)
        assertEquals("a" + "\uD83D\uDE00".repeat(3) + "…", clipped)
        assertTrue(clipped.codePointCount(0, clipped.length) <= 5)
    }

    @Test
    fun clipLeavesShortTextAlone() {
        assertEquals("hello", LinkPreviewParser.clip("hello", 5))
    }

    @Test
    fun bidiOverridesAreRemovedFromRemoteText() {
        val html = """<meta property="og:title" content="gpj.&#x202E;exe safe&#x2066;"><meta property="og:site_name" content="Pay&#x202E;Pal">"""
        val preview = LinkPreviewParser.parse(html, "https://example.com")
        assertEquals("gpj.exe safe", preview.title)
        assertEquals("PayPal", preview.siteName)
    }
}
