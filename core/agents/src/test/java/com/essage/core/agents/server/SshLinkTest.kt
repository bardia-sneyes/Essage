package com.essage.core.agents.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

/**
 * Against a real sshd. Runs only when ESSAGE_SSH_TEST is set to `host:port:user:password`
 * (a throwaway local account), so CI and laptops without one skip it.
 */
class SshLinkTest {
    private val config = System.getenv("ESSAGE_SSH_TEST")?.split(':')

    private fun target(): Pair<SshTarget, String> {
        assumeTrue("ESSAGE_SSH_TEST not set", config != null && config.size == 4)
        val (host, port, user, password) = config!!
        return SshTarget(host, user, port.toInt()) to password
    }

    @Test
    fun passwordThenKeyThenScanAndForward() {
        val (target, password) = target()
        val key = SshKeys.generate("essage-test")
        val first = SshLink.open(target, listOf(SshAuth.Tailnet, SshAuth.Password(password)), null, allowLocal = true)
        assertTrue(first.auth is SshAuth.Password)
        assertTrue(first.run(SshKeys.installCommand(key.publicLine)).ok)
        val pinned = first.hostKey
        first.close()

        val link = SshLink.open(target, listOf(SshAuth.Key(key.privateKey)), pinned, allowLocal = true)
        assertTrue(link.auth is SshAuth.Key)
        val scan = ScanResult.parse(link.run(ServerScripts.scan).out)
        assertEquals("Linux", scan.os)
        assertTrue(scan.home.isNotEmpty())

        link.write("~/.essage-test/hello.txt".replace("~", scan.home), "hi".toByteArray(), "600")
        assertEquals("hi", link.run("cat ~/.essage-test/hello.txt").out)

        // A one-shot HTTP server on the computer's loopback, reached through a forward.
        val serverPort = 18_000 + (System.nanoTime() % 1000).toInt()
        link.run("nohup python3 -c 'import http.server,socketserver; socketserver.TCPServer((\"127.0.0.1\", $serverPort), http.server.SimpleHTTPRequestHandler).handle_request()' >/dev/null 2>&1 &")
        Thread.sleep(800)
        val local = link.forward(serverPort)
        val connection = URL("http://127.0.0.1:$local/").openConnection() as HttpURLConnection
        assertEquals(200, connection.responseCode)
        link.close()
    }

    @Test
    fun changedHostKeyIsRefused() {
        val (target, password) = target()
        val error = runCatching {
            SshLink.open(target, listOf(SshAuth.Password(password)), "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl", allowLocal = true)
        }.exceptionOrNull()
        assertTrue(error is SshException && error.reason == SshException.Reason.HostKeyChanged)
    }
}
