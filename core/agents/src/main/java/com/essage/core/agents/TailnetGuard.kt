package com.essage.core.agents

import com.essage.core.agents.net.AgentException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Agents are reached over Tailscale only. Before every connection the host is resolved and each
 * address it resolves to must be on a tailnet: 100.64.0.0/10 (Tailscale's IPv4 range) or
 * fd7a:115c:a1e0::/48 (its IPv6 range). A MagicDNS name (`laptop`, `laptop.tail1234.ts.net`)
 * resolves to one of those through the Tailscale app, so it passes; a public host never does.
 *
 * [allowLocal] also lets loopback and the emulator's host alias (10.0.2.2) through, for debug
 * builds and tests only.
 */
object TailnetGuard {

    /**
     * Cleans up what the user typed into a base URL: adds a scheme (https for `*.ts.net`, which
     * `tailscale serve` fronts with a certificate, http otherwise), drops a trailing slash and a
     * trailing `/v1` (Essage adds the API path itself). Null when it isn't an address at all.
     */
    fun normalize(input: String): String? {
        var text = input.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        if (!text.contains("://")) {
            val host = text.substringBefore('/').substringBefore(':').lowercase()
            text = (if (host.endsWith(".ts.net")) "https://" else "http://") + text
        }
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host ?: return null
        if (host.isEmpty()) return null
        if (uri.rawQuery != null || uri.rawFragment != null || uri.rawUserInfo != null) return null
        var path = (uri.rawPath ?: "").trimEnd('/')
        if (path.endsWith("/v1")) path = path.removeSuffix("/v1")
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val shownHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "$scheme://${shownHost.lowercase()}$port$path"
    }

    fun hostOf(baseUrl: String): String? = try {
        URI(baseUrl).host?.removePrefix("[")?.removeSuffix("]")
    } catch (e: Exception) {
        null
    }

    /**
     * Throws an [AgentException] (reason NotTailnet or Unreachable) unless every address [baseUrl]'s host resolves to is a tailnet address.
     * [resolve] is the DNS lookup (swapped out in tests).
     */
    fun check(
        baseUrl: String,
        allowLocal: Boolean = false,
        resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    ) {
        val host = hostOf(baseUrl) ?: throw AgentException("That address doesn't look right.", AgentException.Reason.Protocol)
        val addresses = try {
            resolve(host)
        } catch (e: Exception) {
            throw AgentException("Couldn't find $host. Is Tailscale on, on this phone?", AgentException.Reason.Unreachable, e)
        }
        if (addresses.isEmpty()) {
            throw AgentException("Couldn't find $host. Is Tailscale on, on this phone?", AgentException.Reason.Unreachable)
        }
        val outside = addresses.firstOrNull { !isTailnet(it) && !(allowLocal && isLocal(it)) }
        if (outside != null) {
            throw AgentException(
                "$host isn't on your tailnet (${outside.hostAddress}). " +
                    "Essage only talks to agents over Tailscale: use the machine's 100.x address or its MagicDNS name.",
                AgentException.Reason.NotTailnet,
            )
        }
    }

    fun isTailnet(address: InetAddress): Boolean {
        val bytes = address.address
        return when (address) {
            // 100.64.0.0/10: first byte 100, top two bits of the second byte 01.
            is Inet4Address -> (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 0x40
            // fd7a:115c:a1e0::/48
            is Inet6Address -> bytes.size == 16 &&
                (bytes[0].toInt() and 0xFF) == 0xFD && (bytes[1].toInt() and 0xFF) == 0x7A &&
                (bytes[2].toInt() and 0xFF) == 0x11 && (bytes[3].toInt() and 0xFF) == 0x5C &&
                (bytes[4].toInt() and 0xFF) == 0xA1 && (bytes[5].toInt() and 0xFF) == 0xE0
            else -> false
        }
    }

    /** Loopback, or 10.0.2.2: the Android emulator's alias for its host machine. */
    private fun isLocal(address: InetAddress): Boolean {
        if (address.isLoopbackAddress) return true
        val bytes = address.address
        return address is Inet4Address &&
            bytes[0].toInt() == 10 && bytes[1].toInt() == 0 && bytes[2].toInt() == 2 && bytes[3].toInt() == 2
    }
}
