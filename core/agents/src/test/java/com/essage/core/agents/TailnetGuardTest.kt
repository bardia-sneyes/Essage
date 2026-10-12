package com.essage.core.agents

import com.essage.core.agents.net.AgentException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

class TailnetGuardTest {
    private fun ip(text: String) = InetAddress.getByName(text)

    @Test
    fun normalizesWhatPeopleType() {
        assertEquals("http://100.101.102.103:8790", TailnetGuard.normalize("100.101.102.103:8790"))
        assertEquals("http://100.101.102.103:11434", TailnetGuard.normalize(" http://100.101.102.103:11434/v1/ "))
        assertEquals("https://box.tail1234.ts.net", TailnetGuard.normalize("box.tail1234.ts.net"))
        assertEquals("https://box.tail1234.ts.net:8443/agent", TailnetGuard.normalize("HTTPS://Box.tail1234.ts.net:8443/agent/"))
        assertEquals("http://laptop:8790", TailnetGuard.normalize("laptop:8790"))
        assertEquals("http://[fd7a:115c:a1e0::1]:8790", TailnetGuard.normalize("http://[fd7a:115c:a1e0::1]:8790"))
    }

    @Test
    fun rejectsNonAddresses() {
        assertNull(TailnetGuard.normalize(""))
        assertNull(TailnetGuard.normalize("ftp://100.1.1.1"))
        assertNull(TailnetGuard.normalize("not an address"))
        assertNull(TailnetGuard.normalize("http://user:pw@100.64.0.1"))
    }

    @Test
    fun knowsTailscaleRanges() {
        assertTrue(TailnetGuard.isTailnet(ip("100.64.0.1")))
        assertTrue(TailnetGuard.isTailnet(ip("100.127.255.254")))
        assertTrue(TailnetGuard.isTailnet(ip("fd7a:115c:a1e0:ab12::1")))
        assertFalse(TailnetGuard.isTailnet(ip("100.63.255.255")))
        assertFalse(TailnetGuard.isTailnet(ip("100.128.0.1")))
        assertFalse(TailnetGuard.isTailnet(ip("192.168.1.10")))
        assertFalse(TailnetGuard.isTailnet(ip("8.8.8.8")))
        assertFalse(TailnetGuard.isTailnet(ip("fd7a:115c:a1e1::1")))
    }

    @Test
    fun checksEveryResolvedAddress() {
        // A MagicDNS name resolving into the tailnet passes.
        TailnetGuard.check("https://box.tail1234.ts.net", resolve = { listOf(ip("100.100.1.2")) })
        // A name that also resolves outside does not.
        expectRejected { TailnetGuard.check("http://box:80", resolve = { listOf(ip("100.100.1.2"), ip("93.184.216.34")) }) }
        expectRejected { TailnetGuard.check("http://example.com", resolve = { listOf(ip("93.184.216.34")) }) }
        expectRejected { TailnetGuard.check("http://127.0.0.1:1") }
        // Loopback and the emulator's host only with allowLocal (debug builds).
        TailnetGuard.check("http://127.0.0.1:1", allowLocal = true)
        TailnetGuard.check("http://10.0.2.2:1", allowLocal = true)
        expectRejected { TailnetGuard.check("http://10.0.2.3:1", allowLocal = true) }
    }

    private fun expectRejected(block: () -> Unit) {
        try {
            block()
            fail("Expected a rejection")
        } catch (e: AgentException) {
            assertEquals(AgentException.Reason.NotTailnet, e.reason)
        }
    }
}
