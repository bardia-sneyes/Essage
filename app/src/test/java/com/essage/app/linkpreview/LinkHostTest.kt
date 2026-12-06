package com.essage.app.linkpreview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkHostTest {
    @Test
    fun showsTheRegistrableDomainNotTheLookalikePrefix() {
        assertEquals("evil.io", LinkHost.display("https://paypal.com.evil.io/login"))
        assertEquals("example.com", LinkHost.display("https://www.example.com/a?b=c"))
        assertEquals("example.com", LinkHost.display("https://user:pw@EXAMPLE.com:8080/x"))
    }

    @Test
    fun keepsCountrySuffixesTogether() {
        assertEquals("bbc.co.uk", LinkHost.display("https://news.bbc.co.uk/x"))
        assertEquals("evil.co.uk", LinkHost.display("https://paypal.com.evil.co.uk"))
    }

    @Test
    fun ipAddressesAreShownWhole() {
        assertEquals("203.0.113.9", LinkHost.display("http://203.0.113.9/x"))
    }

    @Test
    fun singleScriptNamesStayInUnicode() {
        assertEquals("مثال.ir", LinkHost.display("https://مثال.ir/x"))
        assertEquals("bücher.de", LinkHost.display("https://www.bücher.de/x"))
    }

    @Test
    fun mixedScriptNamesShowPunycode() {
        // A Cyrillic "а" among Latin letters.
        val shown = LinkHost.display("https://pаypal.com/login")!!
        assertTrue(shown, shown.startsWith("xn--"))
        assertTrue(shown.all { it.code < 128 })
    }

    @Test
    fun latinWithHanIsNotMixed() {
        assertFalse(LinkHost.mixesScripts("a漢"))
        assertTrue(LinkHost.mixesScripts("aа"))
        assertFalse(LinkHost.mixesScripts("abc-123"))
    }

    @Test
    fun noHostIsNull() {
        assertNull(LinkHost.display("https:///x"))
    }

    @Test
    fun sameSiteIgnoresWwwAndCase() {
        assertTrue(sameSite("WWW.Example.com", "example.com"))
        assertFalse(sameSite("PayPal", "evil.io"))
    }
}
