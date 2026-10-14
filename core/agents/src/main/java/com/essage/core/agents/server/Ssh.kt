package com.essage.core.agents.server

import com.essage.core.agents.TailnetGuard
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.UserAuthException
import net.schmizz.sshj.userauth.method.AuthNone
import java.io.Closeable
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.PublicKey
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A failure on the SSH side, with a [message] fit to show the user as is. */
class SshException(message: String, val reason: Reason, cause: Throwable? = null) : IOException(message, cause) {
    enum class Reason {
        /** The computer can't be found or doesn't answer on its SSH port. */
        Unreachable,

        /** The address is outside the tailnet. */
        NotTailnet,

        /** The computer's identity differs from the one Essage saw before. */
        HostKeyChanged,

        /** Every sign-in method was refused. */
        AuthFailed,

        /** A command or transfer failed. */
        Failed,
    }
}

/** How Essage signs in, tried in order. */
sealed interface SshAuth {
    /** Tailscale SSH: the tailnet itself vouches for the phone, so nothing is sent. */
    data object Tailnet : SshAuth

    /** Essage's own key, an OpenSSH private key (installed on the computer at first sign-in). */
    data class Key(val privateKey: String) : SshAuth

    /** The account password, typed once to install the key. Never stored. */
    data class Password(val password: String) : SshAuth
}

/** Where to sign in. */
data class SshTarget(val host: String, val user: String, val port: Int = 22)

/** What a command left behind. */
data class ExecResult(val exit: Int, val out: String, val err: String) {
    val ok: Boolean get() = exit == 0
}

/**
 * One SSH connection to the user's computer, over Tailscale. Runs commands, writes files and
 * forwards ports from the phone to the computer, so agents that only listen on the computer
 * itself are reachable without changing how they are set up. Blocking: call from an IO thread.
 */
class SshLink private constructor(
    private val client: SSHClient,
    val target: SshTarget,
    /** The computer's host key, `type base64`, to pin for next time. */
    val hostKey: String,
    /** The sign-in that worked. */
    val auth: SshAuth,
) : Closeable {

    private val forwards = mutableListOf<ServerSocket>()

    val isConnected: Boolean get() = client.isConnected && client.isAuthenticated

    /**
     * Runs [command] in the account's shell and waits up to [timeoutSeconds]. [stdin] is written
     * first and closed. Output past [MAX_OUTPUT] bytes is cut.
     */
    fun run(command: String, stdin: ByteArray? = null, timeoutSeconds: Long = 120): ExecResult {
        try {
            client.startSession().use { session ->
                val cmd = session.exec(command)
                if (stdin != null) {
                    cmd.outputStream.use { it.write(stdin) }
                } else {
                    cmd.outputStream.close()
                }
                // Read both streams at once: a full stderr pipe must not block stdout.
                var err = ""
                val errReader = thread(name = "ssh-stderr", isDaemon = true) {
                    err = cmd.errorStream.readCapped()
                }
                val out = cmd.inputStream.readCapped()
                errReader.join(TimeUnit.SECONDS.toMillis(timeoutSeconds))
                cmd.join(timeoutSeconds, TimeUnit.SECONDS)
                return ExecResult(cmd.exitStatus ?: -1, out, err)
            }
        } catch (e: IOException) {
            throw SshException("Lost the connection to ${target.host}.", SshException.Reason.Failed, e)
        }
    }

    /** Runs a POSIX sh [script] whatever the account's own shell is (see [Recipes]). */
    fun sh(script: String, timeoutSeconds: Long = 120): ExecResult = run("sh -c " + Shell.quote(script), timeoutSeconds = timeoutSeconds)

    /** Writes [bytes] to [path] on the computer (parent folders created), with [mode] like `600`. */
    fun write(path: String, bytes: ByteArray, mode: String = "644") {
        val quoted = Shell.quote(path)
        val parent = Shell.quote(path.substringBeforeLast('/', "."))
        val result = run("mkdir -p $parent && cat > $quoted && chmod $mode $quoted", stdin = bytes)
        if (!result.ok) {
            throw SshException("Couldn't write $path on ${target.host}: ${result.err.trim().take(200)}", SshException.Reason.Failed)
        }
    }

    /**
     * Forwards a port on the phone to [remotePort] on the computer's own loopback. Returns the
     * phone's port; it stays open until [close].
     */
    fun forward(remotePort: Int, remoteHost: String = "127.0.0.1"): Int {
        val socket = ServerSocket()
        socket.reuseAddress = true
        socket.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
        val forwarder = client.newLocalPortForwarder(Parameters("127.0.0.1", socket.localPort, remoteHost, remotePort), socket)
        thread(name = "ssh-forward-$remotePort", isDaemon = true) {
            try {
                forwarder.listen()
            } catch (e: IOException) {
                // Closed with the link.
            }
        }
        synchronized(forwards) { forwards += socket }
        return socket.localPort
    }

    override fun close() {
        synchronized(forwards) {
            forwards.forEach { runCatching { it.close() } }
            forwards.clear()
        }
        runCatching { client.disconnect() }
    }

    private fun java.io.InputStream.readCapped(): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            if (out.size() < MAX_OUTPUT) out.write(buffer, 0, minOf(n, MAX_OUTPUT - out.size()))
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val MAX_OUTPUT = 1 shl 20
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val KEEP_ALIVE_SECONDS = 20
        private const val CHECK_MODE_TIMEOUT_MS = 10 * 60_000

        /**
         * Connects to [target] and signs in with the first of [auths] that works. [knownHostKey]
         * is the key pinned at first contact: a different one is refused. [allowLocal] lets
         * loopback through (tests only). [onBanner] gets what the computer says while signing in:
         * Tailscale SSH in check mode sends a link there and waits until the user opens it.
         */
        fun open(
            target: SshTarget,
            auths: List<SshAuth>,
            knownHostKey: String?,
            allowLocal: Boolean = false,
            onBanner: (String) -> Unit = {},
        ): SshLink {
            SshCrypto.install()
            try {
                TailnetGuard.check("ssh://${target.host}:${target.port}", allowLocal)
            } catch (e: com.essage.core.agents.net.AgentException) {
                val reason = if (e.reason == com.essage.core.agents.net.AgentException.Reason.NotTailnet) {
                    SshException.Reason.NotTailnet
                } else {
                    SshException.Reason.Unreachable
                }
                throw SshException(e.message ?: "Can't reach ${target.host}.", reason, e)
            }
            val config = DefaultConfig().apply {
                keepAliveProvider = net.schmizz.keepalive.KeepAliveProvider.KEEP_ALIVE
            }
            val client = SSHClient(config)
            var seenKey: String? = null
            client.addHostKeyVerifier(object : HostKeyVerifier {
                override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                    val encoded = encode(key)
                    seenKey = encoded
                    return knownHostKey == null || knownHostKey == encoded
                }

                override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
            })
            client.connectTimeout = CONNECT_TIMEOUT_MS
            client.timeout = 0
            try {
                client.connect(target.host, target.port)
            } catch (e: TransportException) {
                runCatching { client.disconnect() }
                if (knownHostKey != null && seenKey != null && seenKey != knownHostKey) {
                    throw SshException(
                        "${target.host} has a different identity than before. If you reinstalled it, remove it from Essage and add it again.",
                        SshException.Reason.HostKeyChanged,
                        e,
                    )
                }
                throw SshException("Couldn't open a secure connection to ${target.host}.", SshException.Reason.Unreachable, e)
            } catch (e: IOException) {
                runCatching { client.disconnect() }
                throw unreachable(target, e)
            }
            client.connection.keepAlive.keepAliveInterval = KEEP_ALIVE_SECONDS
            for (auth in auths) {
                try {
                    when (auth) {
                        SshAuth.Tailnet -> tailnetSignIn(client, target.user, onBanner)
                        is SshAuth.Key -> client.authPublickey(target.user, client.loadKeys(auth.privateKey, null, null))
                        is SshAuth.Password -> client.authPassword(target.user, auth.password)
                    }
                } catch (e: UserAuthException) {
                    continue
                } catch (e: TransportException) {
                    break
                }
                if (client.isAuthenticated) return SshLink(client, target, seenKey.orEmpty(), auth)
            }
            runCatching { client.disconnect() }
            throw SshException(
                "${target.host} didn't let ${target.user} sign in.",
                SshException.Reason.AuthFailed,
            )
        }

        /**
         * Tailscale SSH's sign-in: the `none` method. In check mode the computer holds it open
         * (up to half an hour) until the user confirms in the browser, with the link in a banner.
         */
        private fun tailnetSignIn(client: SSHClient, user: String, onBanner: (String) -> Unit) {
            val transport = client.transport
            val before = transport.timeoutMs
            transport.timeoutMs = CHECK_MODE_TIMEOUT_MS
            val watcher = thread(name = "ssh-banner", isDaemon = true) {
                var last: String? = null
                try {
                    while (true) {
                        val banner = client.userAuth.banner
                        if (!banner.isNullOrBlank() && banner != last) {
                            last = banner
                            onBanner(banner)
                        }
                        Thread.sleep(400)
                    }
                } catch (e: InterruptedException) {
                    // Signed in, or gave up.
                }
            }
            try {
                client.auth(user, AuthNone())
            } finally {
                watcher.interrupt()
                transport.timeoutMs = before
            }
        }

        private fun unreachable(target: SshTarget, e: IOException): SshException = when (e) {
            is UnknownHostException -> SshException("Couldn't find ${target.host}. Is Tailscale on, on this phone?", SshException.Reason.Unreachable, e)
            is SocketTimeoutException, is NoRouteToHostException -> SshException(
                "${target.host} didn't answer. Is it on and connected to Tailscale?",
                SshException.Reason.Unreachable,
                e,
            )
            is ConnectException -> SshException(
                "${target.host} isn't accepting SSH. Turn on Tailscale SSH there (tailscale set --ssh) or Remote Login.",
                SshException.Reason.Unreachable,
                e,
            )
            else -> SshException("Couldn't connect to ${target.host}.", SshException.Reason.Unreachable, e)
        }

        /** A host key as `type base64`, the form known_hosts uses. */
        fun encode(key: PublicKey): String {
            val blob = Buffer.PlainBuffer().putPublicKey(key).compactData
            val type = net.schmizz.sshj.common.KeyType.fromKey(key).toString()
            return "$type ${Base64.getEncoder().encodeToString(blob)}"
        }

        /** SHA-256 fingerprint of a pinned key, as `ssh-keygen -l` prints it. */
        fun fingerprint(hostKey: String): String {
            val blob = Base64.getDecoder().decode(hostKey.substringAfter(' '))
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(blob)
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        }
    }
}

/** Quoting for the POSIX shell on the other end. */
object Shell {
    /** [value] as one single-quoted shell word. */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
