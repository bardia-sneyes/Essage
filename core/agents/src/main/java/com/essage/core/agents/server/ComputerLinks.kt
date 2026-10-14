package com.essage.core.agents.server

import android.util.Log
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentStore
import com.essage.core.agents.Computer
import com.essage.core.agents.net.AgentException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps one SSH link per computer open while its agents are in use, and the port forwards that
 * carry their traffic. An agent on a computer has a base URL on the computer's own loopback
 * (`http://127.0.0.1:8790`); [baseUrl] turns it into the phone-side end of a forward.
 */
class ComputerLinks(
    private val store: AgentStore,
    /** Tests: the computer is this machine. */
    private val allowLocal: Boolean = false,
) {
    private class Open(val link: SshLink, val forwards: ConcurrentHashMap<Int, Int> = ConcurrentHashMap())

    private val open = ConcurrentHashMap<Long, Open>()
    private val locks = ConcurrentHashMap<Long, Any>()

    /**
     * Where the phone reaches [agent]: its own address for a tailnet agent, else a forward through
     * its computer's SSH link (made now if needed). Blocking.
     */
    fun baseUrl(agent: Agent): String {
        val computerId = agent.computerId ?: return agent.baseUrl
        val uri = URI(agent.baseUrl)
        val remotePort = if (uri.port > 0) uri.port else 80
        val local = forward(computerId, remotePort)
        return "http://127.0.0.1:$local" + (uri.rawPath ?: "").trimEnd('/')
    }

    /** The phone-side port forwarded to [remotePort] on computer [computerId]. */
    fun forward(computerId: Long, remotePort: Int): Int {
        val current = connection(computerId)
        current.forwards[remotePort]?.let { return it }
        synchronized(lockFor(computerId)) {
            current.forwards[remotePort]?.let { return it }
            val port = current.link.forward(remotePort)
            current.forwards[remotePort] = port
            return port
        }
    }

    /** Runs [command] on computer [computerId] (setting an agent up again, starting it). */
    fun run(computerId: Long, command: String, timeoutSeconds: Long = 120): ExecResult =
        connection(computerId).link.run(command, timeoutSeconds = timeoutSeconds)

    /** Drops the link to [computerId]; the next request opens a fresh one. */
    fun drop(computerId: Long) {
        open.remove(computerId)?.link?.close()
    }

    fun closeAll() {
        open.keys.toList().forEach(::drop)
    }

    private fun connection(computerId: Long): Open {
        open[computerId]?.takeIf { it.link.isConnected }?.let { return it }
        synchronized(lockFor(computerId)) {
            open[computerId]?.let { existing ->
                if (existing.link.isConnected) return existing
                existing.link.close()
                open.remove(computerId)
            }
            val computer = store.computer(computerId)
                ?: throw AgentException("This agent's computer was removed.", AgentException.Reason.NotFound)
            val link = try {
                connect(computer)
            } catch (e: SshException) {
                throw AgentException(e.message ?: "Can't reach ${computer.name}.", AgentException.Reason.Unreachable, e)
            }
            return Open(link).also { open[computerId] = it }
        }
    }

    private fun connect(computer: Computer): SshLink {
        val auths = buildList {
            store.computerKey(computer.id)?.let { add(SshAuth.Key(it)) }
            add(SshAuth.Tailnet)
        }
        Log.i(TAG, "Connecting to ${computer.name}")
        return SshLink.open(
            SshTarget(computer.host, computer.user, computer.port),
            auths,
            knownHostKey = computer.hostKey.ifEmpty { null },
            allowLocal = allowLocal,
        )
    }

    private fun lockFor(computerId: Long): Any = locks.getOrPut(computerId) { Any() }

    private companion object {
        const val TAG = "ComputerLinks"
    }
}
