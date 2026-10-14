package com.essage.core.agents.server

import com.essage.core.agents.AgentKind
import com.essage.core.agents.net.AgentException
import com.essage.core.agents.net.ChannelClient
import com.essage.core.agents.net.OpenAiClient
import com.essage.core.agents.net.OpenCodeClient
import kotlinx.coroutines.runBlocking
import java.security.SecureRandom
import java.util.Base64

/** An agent Essage can set up on the computer, as the scan found it. */
data class Offer(
    val id: String,
    val kind: AgentKind,
    /** What the user sees: "Claude Code", "Ollama". */
    val name: String,
    val state: State,
    /** Its version, when it has one. */
    val detail: String = "",
    /** What it needs before it can be set up ([State.Blocked]). */
    val blocker: Blocker? = null,
    /** The port it answers on the computer (local model servers). */
    val port: Int = kind.defaultPort,
) {
    enum class State {
        /** Installed and ready to set up. */
        Ready,

        /** Already answering. */
        Running,

        /** Not on this computer. */
        Missing,

        /** On the computer, but something it needs is missing ([blocker] says what). */
        Blocked,
    }

    enum class Blocker {
        /** tmux or screen, to keep Claude Code running. */
        Terminal,

        /** Node.js 18+, and Essage can't fetch it for this system. */
        Node,

        /** curl or wget, to fetch Node.js. */
        Download,
    }

    val canSetUp: Boolean get() = state == State.Ready || state == State.Running
}

/** One step of setting an agent up, as the progress list shows it. */
data class SetupStep(val offerId: String, val kind: Kind, val state: State) {
    enum class Kind {
        /** Getting Node.js ready (Claude Code's channel runs on it). */
        Node,

        /** Adding Essage's channel to Claude Code. */
        Channel,

        /** Preparing the agent's server (password, start scripts). */
        Prepare,

        /** Turning on the agent's API server. */
        EnableApi,

        Start,

        /** Waiting for the user to confirm Claude Code's development channel warning. */
        Confirm,

        /** Reading its access token. */
        Token,

        /** Checking it answers through the SSH link. */
        Check,

        /** Listing a model server's models. */
        Models,
    }

    enum class State { Running, Done, Failed }
}

/** How setting one agent up ended. */
sealed interface SetupOutcome {
    /** Ready to save: an agent at [port] on the computer's own loopback. */
    data class Ready(
        val offer: Offer,
        val name: String,
        val port: Int,
        val token: String?,
        val model: String = "",
        /** Something the user should know, such as OpenCode having no model provider yet. */
        val note: String? = null,
    ) : SetupOutcome

    /** Claude Code waits on its development channel warning; [ServerSetup.confirmClaude] goes on. */
    data class NeedsConfirm(val offer: Offer, val port: Int, val token: String) : SetupOutcome

    data class Failed(val offer: Offer, val message: String, val log: String? = null) : SetupOutcome
}

/**
 * Sets agents up on a computer Essage is signed in to: what [offers] lists from the [scan], each
 * made to answer on the computer's loopback and started so it keeps running. Every step is
 * reported to [progress]. Blocking: call from an IO thread.
 *
 * Nothing is installed system-wide. Essage's files go in `~/.essage`: a private Node.js when the
 * computer has none new enough, the Claude Code channel, start scripts and logs.
 */
class ServerSetup(
    private val link: SshLink,
    val scan: ScanResult,
    /** The bundled Claude Code channel (essage-channel.mjs). */
    private val bridge: () -> ByteArray,
    /** Tests: the computer is this machine. */
    private val allowLocal: Boolean = false,
    private val random: SecureRandom = SecureRandom(),
) {
    private val home = scan.home.trimEnd('/')
    private val dir = "$home/${Recipes.DIR}"

    /** What can be set up, in the order the user sees it. */
    fun offers(): List<Offer> = buildList {
        add(claudeOffer())
        add(programOffer("opencode", AgentKind.OpenCode, "OpenCode"))
        add(programOffer("hermes", AgentKind.Hermes, "Hermes"))
        add(programOffer("openclaw", AgentKind.OpenClaw, "OpenClaw"))
        LOCAL_SERVERS.forEach { server ->
            val running = server.port in scan.openPorts
            val installed = server.program != null && scan.has(server.program)
            if (running || installed) {
                add(
                    Offer(
                        id = server.id,
                        kind = AgentKind.OpenAi,
                        name = server.name,
                        state = if (running) Offer.State.Running else Offer.State.Ready,
                        detail = scan.versions[server.program].orEmpty(),
                        port = server.port,
                    ),
                )
            }
        }
    }

    private fun claudeOffer(): Offer {
        val base = Offer(ID_CLAUDE, AgentKind.ClaudeCode, "Claude Code", Offer.State.Ready, scan.claudeVersion.orEmpty())
        return when {
            !scan.has("claude") -> base.copy(state = Offer.State.Missing)
            !scan.canKeepRunning -> base.copy(state = Offer.State.Blocked, blocker = Offer.Blocker.Terminal)
            scan.node == null && Recipes.nodePlatform(scan.os, scan.arch) == null -> base.copy(state = Offer.State.Blocked, blocker = Offer.Blocker.Node)
            !scan.hasCurl && !scan.hasWget && scan.node == null -> base.copy(state = Offer.State.Blocked, blocker = Offer.Blocker.Download)
            else -> base
        }
    }

    private fun programOffer(program: String, kind: AgentKind, name: String): Offer {
        val version = scan.versions[program].orEmpty()
        return when {
            !scan.has(program) -> Offer(program, kind, name, Offer.State.Missing)
            kind.defaultPort in scan.openPorts && kind != AgentKind.OpenCode -> Offer(program, kind, name, Offer.State.Running, version)
            else -> Offer(program, kind, name, Offer.State.Ready, version)
        }
    }

    /** Sets [offer] up. [folder] is where coding agents work (absolute or `~/…`). */
    fun setUp(offer: Offer, folder: String, progress: (SetupStep) -> Unit): SetupOutcome {
        val steps = Steps(offer.id, progress)
        return try {
            when (offer.id) {
                ID_CLAUDE -> claudeCode(offer, absolute(folder), steps)
                "opencode" -> openCode(offer, absolute(folder), steps)
                "hermes" -> hermes(offer, steps)
                "openclaw" -> openClaw(offer, steps)
                else -> localModels(offer, steps)
            }
        } catch (e: SetupFailure) {
            steps.fail()
            SetupOutcome.Failed(offer, e.message ?: "Setup failed.", e.log)
        } catch (e: SshException) {
            steps.fail()
            SetupOutcome.Failed(offer, e.message ?: "Lost the connection.")
        }
    }

    // ---- Claude Code ----------------------------------------------------------------------------

    private fun claudeCode(offer: Offer, folder: String, steps: Steps): SetupOutcome {
        val node = steps.run(SetupStep.Kind.Node) { node() }
        val port = AgentKind.ClaudeCode.defaultPort
        val bridgePath = "$dir/essage-channel.mjs"
        val token = steps.run(SetupStep.Kind.Channel) {
            link.write(bridgePath, bridge(), "644")
            val token = values(link.sh(Recipes.channelToken(newToken())), "token")["token"]
                ?: throw SetupFailure("Couldn't create the channel's access key.")
            sh(
                "mkdir -p ${Shell.quote(folder)}\n" + Recipes.claudeRegister(node, bridgePath, port, folder),
                "Claude Code didn't accept the channel.",
            )
            link.write("$dir/run-claude-code.sh", launcher(folder, "exec claude --dangerously-load-development-channels server:essage").toByteArray(), "700")
            link.write(
                "$dir/start-claude-code.sh",
                Recipes.start("claude-code", port, "sh $dir/run-claude-code.sh", Recipes.Keep.Terminal, answersDialogs = true).toByteArray(),
                "700",
            )
            token
        }
        return startClaude(offer, port, token, steps, confirm = false)
    }

    /** After the user confirmed Claude Code's development channel warning on the phone. */
    fun confirmClaude(pending: SetupOutcome.NeedsConfirm, progress: (SetupStep) -> Unit): SetupOutcome {
        val steps = Steps(pending.offer.id, progress)
        return try {
            startClaude(pending.offer, pending.port, pending.token, steps, confirm = true)
        } catch (e: SetupFailure) {
            steps.fail()
            SetupOutcome.Failed(pending.offer, e.message ?: "Setup failed.", e.log)
        } catch (e: SshException) {
            steps.fail()
            SetupOutcome.Failed(pending.offer, e.message ?: "Lost the connection.")
        }
    }

    private fun startClaude(offer: Offer, port: Int, token: String, steps: Steps, confirm: Boolean): SetupOutcome {
        val started = steps.run(SetupStep.Kind.Start) {
            val result = link.sh(Recipes.runStart("claude-code", confirm), timeoutSeconds = 120)
            val v = values(result)
            when (v["state"]) {
                "running", "started" -> true
                "confirm" -> false
                "signed-out" -> throw SetupFailure("Claude Code isn't signed in on ${scan.hostname}. Run claude there once, sign in, then try again.")
                "channels-off" -> throw SetupFailure(v["detail"]?.let { "Claude Code says: $it" } ?: "Channels aren't available for this Claude Code account.")
                "no-terminal" -> throw SetupFailure("Install tmux on ${scan.hostname} so Claude Code can keep running.")
                else -> throw SetupFailure("Claude Code didn't start.", v["log"])
            }
        }
        if (!started) {
            steps.pause(SetupStep.Kind.Confirm)
            return SetupOutcome.NeedsConfirm(offer, port, token)
        }
        steps.run(SetupStep.Kind.Check) {
            check { ChannelClient(forwarded(port), token, allowLocal = true).info() }
        }
        return SetupOutcome.Ready(offer, "Claude Code", port, token)
    }

    // ---- OpenCode -------------------------------------------------------------------------------

    private fun openCode(offer: Offer, folder: String, steps: Steps): SetupOutcome {
        val port = OPENCODE_PORT
        val password = steps.run(SetupStep.Kind.Prepare) {
            val password = values(link.sh(secretFile("opencode.password", newToken())), "secret")["secret"]
                ?: throw SetupFailure("Couldn't create OpenCode's password.")
            link.sh("mkdir -p ${Shell.quote(folder)}")
            val run = launcher(
                folder,
                "OPENCODE_SERVER_PASSWORD=\$(cat $dir/opencode.password)\n" +
                    "OPENCODE_PASSWORD=\$OPENCODE_SERVER_PASSWORD\n" +
                    "export OPENCODE_SERVER_PASSWORD OPENCODE_PASSWORD\n" +
                    "exec opencode serve --port $port --hostname 127.0.0.1",
            )
            link.write("$dir/run-opencode.sh", run.toByteArray(), "700")
            link.write("$dir/start-opencode.sh", Recipes.start("opencode", port, "sh $dir/run-opencode.sh", Recipes.Keep.Background).toByteArray(), "700")
            password
        }
        steps.run(SetupStep.Kind.Start) { started("opencode", "OpenCode") }
        val models = steps.run(SetupStep.Kind.Check) {
            check {
                val client = OpenCodeClient(forwarded(port), password, allowLocal = true)
                val info = client.info()
                runCatching { client.models(info.v2) }.getOrDefault(emptyList())
            }
        }
        val note = if (models.isEmpty()) "OpenCode has no model provider yet. Run opencode auth login on ${scan.hostname}." else null
        return SetupOutcome.Ready(offer, "OpenCode", port, password, note = note)
    }

    // ---- Hermes ---------------------------------------------------------------------------------

    private fun hermes(offer: Offer, steps: Steps): SetupOutcome {
        val api = steps.run(SetupStep.Kind.EnableApi) {
            values(link.sh(Recipes.hermesApi(newToken())), "key")
        }
        val key = api["key"] ?: throw SetupFailure("Couldn't turn on Hermes' API server.")
        val port = api["port"]?.toIntOrNull() ?: AgentKind.Hermes.defaultPort
        steps.run(SetupStep.Kind.Start) {
            link.write("$dir/run-hermes.sh", launcher(home, "exec hermes gateway run").toByteArray(), "700")
            link.write("$dir/start-hermes.sh", Recipes.start("hermes", port, "sh $dir/run-hermes.sh", Recipes.Keep.Background, waitSeconds = 90).toByteArray(), "700")
            // A gateway already running as a service has to read the new settings.
            link.sh(Recipes.hermesRestart(port), timeoutSeconds = 60)
            started("hermes", "Hermes")
        }
        steps.run(SetupStep.Kind.Check) {
            check { OpenAiClient(forwarded(port), key, allowLocal = true).models() }
        }
        return SetupOutcome.Ready(offer, "Hermes", port, key, model = AgentKind.Hermes.defaultModel)
    }

    // ---- OpenClaw -------------------------------------------------------------------------------

    private fun openClaw(offer: Offer, steps: Steps): SetupOutcome {
        val port = AgentKind.OpenClaw.defaultPort
        steps.run(SetupStep.Kind.EnableApi) {
            sh(Recipes.openClawEnable(), "OpenClaw didn't accept the setting.")
        }
        steps.run(SetupStep.Kind.Start) {
            link.write("$dir/run-openclaw.sh", launcher(home, "exec openclaw gateway run").toByteArray(), "700")
            link.write("$dir/start-openclaw.sh", Recipes.start("openclaw", port, "sh $dir/run-openclaw.sh", Recipes.Keep.Background, waitSeconds = 90).toByteArray(), "700")
            started("openclaw", "OpenClaw")
        }
        val token = steps.run(SetupStep.Kind.Token) {
            link.write("$dir/openclaw-token.js", Recipes.OPENCLAW_TOKEN_JS.toByteArray(), "600")
            Recipes.values(link.sh(Recipes.openClawToken()).out)["token"]
        }
        steps.run(SetupStep.Kind.Check) {
            check { OpenAiClient(forwarded(port), token, allowLocal = true).models() }
        }
        return SetupOutcome.Ready(offer, "OpenClaw", port, token, model = AgentKind.OpenClaw.defaultModel)
    }

    // ---- Ollama, LM Studio, llama.cpp, vLLM -----------------------------------------------------

    private fun localModels(offer: Offer, steps: Steps): SetupOutcome {
        val server = LOCAL_SERVERS.first { it.id == offer.id }
        if (offer.state != Offer.State.Running && server.launch != null) {
            steps.run(SetupStep.Kind.Start) {
                link.write("$dir/run-${server.id}.sh", launcher(home, server.launch).toByteArray(), "700")
                link.write("$dir/start-${server.id}.sh", Recipes.start(server.id, server.port, "sh $dir/run-${server.id}.sh", Recipes.Keep.Background).toByteArray(), "700")
                started(server.id, server.name)
            }
        }
        val models = steps.run(SetupStep.Kind.Models) {
            check { OpenAiClient(forwarded(server.port), null, allowLocal = true).models() }
        }
        val note = if (models.isEmpty()) "${server.name} has no models yet." else null
        return SetupOutcome.Ready(offer, server.name, server.port, null, model = models.firstOrNull().orEmpty(), note = note)
    }

    // ---- Helpers --------------------------------------------------------------------------------

    /** A Node.js 18+ on the computer: its own, or Essage's private copy (fetched now if needed). */
    private fun node(): String {
        scan.nodePath?.let { return it }
        val existing = link.sh("[ -x $dir/node/bin/node ] && $dir/node/bin/node --version")
        if (existing.ok && ScanResult.nodeMajor(existing.out) >= ScanResult.MIN_NODE) return "$dir/node/bin/node"
        val platform = Recipes.nodePlatform(scan.os, scan.arch)
            ?: throw SetupFailure("Essage can't get Node.js for ${scan.os} ${scan.arch}. Install Node.js 18 or newer there.")
        val result = link.sh(Recipes.installNode(platform), timeoutSeconds = 300)
        return values(result, "node")["node"]
            ?: throw SetupFailure("Couldn't download Node.js on ${scan.hostname}.", (result.err + result.out).trim().takeLast(600))
    }

    private fun started(name: String, label: String) {
        val v = values(link.sh(Recipes.runStart(name), timeoutSeconds = 150))
        when (v["state"]) {
            "running", "started" -> Unit
            "timeout" -> throw SetupFailure("$label took too long to start.", v["log"])
            else -> throw SetupFailure("$label didn't start.", v["log"])
        }
    }

    /** Runs a check through a port forward, turning its failure into a setup failure. */
    private fun <T> check(block: suspend () -> T): T = try {
        runBlocking { block() }
    } catch (e: AgentException) {
        throw SetupFailure(e.message?.replace("127.0.0.1", scan.hostname.ifEmpty { link.target.host }) ?: "It doesn't answer.")
    }

    private val forwards = HashMap<Int, Int>()

    private fun forwarded(port: Int): String = "http://127.0.0.1:" + forwards.getOrPut(port) { link.forward(port) }

    /** A run script: Essage's PATH, the folder, then [body]. */
    private fun launcher(folder: String, body: String): String =
        ServerScripts.PATH_PREFIX + "\ncd ${Shell.quote(folder)} || exit 1\n" + body + "\n"

    /** Makes `~/.essage/<name>` hold a secret (keeping one made before) and prints `secret=`. */
    private fun secretFile(name: String, fresh: String): String =
        "umask 077; mkdir -p $dir; f=$dir/$name; [ -s \"\$f\" ] || echo $fresh > \"\$f\"; chmod 600 \"\$f\"; echo secret=\$(head -n 1 \"\$f\")"

    private fun sh(script: String, failure: String): ExecResult {
        val result = link.sh(script)
        if (!result.ok) throw SetupFailure(failure, (result.err + "\n" + result.out).trim().takeLast(600))
        return result
    }

    private fun values(result: ExecResult, vararg required: String): Map<String, String> {
        val v = Recipes.values(result.out)
        if (required.any { it !in v } && !result.ok) {
            throw SetupFailure("A setup step failed on ${scan.hostname}.", (result.err + "\n" + result.out).trim().takeLast(600))
        }
        return v
    }

    private fun absolute(folder: String): String {
        val f = folder.trim().ifEmpty { DEFAULT_FOLDER }
        return when {
            f == "~" -> home
            f.startsWith("~/") -> home + f.substring(1)
            f.startsWith("/") -> f
            else -> "$home/$f"
        }.trimEnd('/')
    }

    private fun newToken(): String {
        val bytes = ByteArray(24)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private class SetupFailure(message: String, val log: String? = null) : Exception(message)

    private class Steps(private val offerId: String, private val progress: (SetupStep) -> Unit) {
        private var current: SetupStep.Kind? = null

        fun <T> run(label: SetupStep.Kind, block: () -> T): T {
            current = label
            progress(SetupStep(offerId, label, SetupStep.State.Running))
            val value = block()
            progress(SetupStep(offerId, label, SetupStep.State.Done))
            current = null
            return value
        }

        fun pause(label: SetupStep.Kind) {
            progress(SetupStep(offerId, label, SetupStep.State.Running))
        }

        fun fail() {
            current?.let { progress(SetupStep(offerId, it, SetupStep.State.Failed)) }
        }
    }

    /** A local model server the scan looks for. */
    private data class LocalServer(val id: String, val name: String, val port: Int, val program: String?, val launch: String?)

    companion object {
        const val ID_CLAUDE = "claude"

        /** Essage's own OpenCode server, kept off 4096 so a server the user runs there isn't disturbed. */
        const val OPENCODE_PORT = 4196

        /** Where coding agents work unless the user picks a folder. */
        const val DEFAULT_FOLDER = "~/Essage"

        private val LOCAL_SERVERS = listOf(
            LocalServer("ollama", "Ollama", 11434, "ollama", "exec ollama serve"),
            // lms hands the server to the LM Studio app and returns; the pause keeps the start
            // script from taking that for a crash before the port opens.
            LocalServer("lmstudio", "LM Studio", 1234, "lms", "lms server start --port 1234 && sleep 30"),
            LocalServer("vllm", "vLLM", 8000, null, null),
            LocalServer("llamacpp", "llama.cpp", 9931, null, null),
            LocalServer("llamacpp-8080", "llama.cpp", 8080, null, null),
        )
    }
}
