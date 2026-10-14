package com.essage.core.agents.server

import com.essage.core.agents.Agent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.AgentStore
import com.essage.core.agents.net.AgentException
import java.net.URI

/** How starting an agent on its computer went. */
sealed interface StartResult {
    data object Started : StartResult

    /** Claude Code shows its development channel warning; start again with `confirm` once the user agrees. */
    data object NeedsConfirm : StartResult

    data class Failed(val message: String) : StartResult
}

/** Whether an agent on a computer is answering, as far as Essage can tell over SSH. */
enum class Liveness {
    /** Something answers on its port. */
    Up,

    /** The computer is reachable but the agent isn't running. */
    Down,

    /** The computer itself can't be reached. */
    Unreachable,
}

/**
 * Starts agents again on their computers, with the start scripts setup left in `~/.essage`.
 * Blocking: call from an IO thread.
 */
class AgentLauncher(private val store: AgentStore, private val links: ComputerLinks) {

    fun liveness(agent: Agent): Liveness {
        val computerId = agent.computerId ?: return Liveness.Up
        val port = port(agent)
        return try {
            val result = links.run(computerId, "sh -c " + Shell.quote(Recipes.KNOCK + "\nknock $port"), timeoutSeconds = 20)
            if (result.out.contains("open")) Liveness.Up else Liveness.Down
        } catch (e: AgentException) {
            Liveness.Unreachable
        } catch (e: SshException) {
            Liveness.Unreachable
        }
    }

    /** Runs the agent's start script. [confirm] answers Claude Code's development channel warning. */
    fun start(agent: Agent, confirm: Boolean = false): StartResult {
        val computerId = agent.computerId ?: return StartResult.Failed("${agent.name} isn't on a computer Essage set up.")
        val name = scriptName(agent) ?: return StartResult.Failed("Essage can't start ${agent.name}. Start it on the computer.")
        val computer = store.computer(computerId)?.name ?: "the computer"
        val result = try {
            links.run(computerId, "sh -c " + Shell.quote(Recipes.runStart(name, confirm)), timeoutSeconds = 150)
        } catch (e: AgentException) {
            return StartResult.Failed(e.message ?: "Can't reach $computer.")
        } catch (e: SshException) {
            return StartResult.Failed(e.message ?: "Can't reach $computer.")
        }
        val values = Recipes.values(result.out)
        return when (values["state"]) {
            "running", "started" -> StartResult.Started
            "confirm" -> StartResult.NeedsConfirm
            "signed-out" -> StartResult.Failed("Claude Code isn't signed in on $computer. Run claude there once and sign in.")
            "channels-off" -> StartResult.Failed(values["detail"]?.let { "Claude Code says: $it" } ?: "Channels aren't available for this Claude Code account.")
            "no-terminal" -> StartResult.Failed("Install tmux on $computer so ${agent.name} can keep running.")
            null -> if (result.err.contains("No such file") || result.err.contains("can't open")) {
                StartResult.Failed("Set ${agent.name} up again from Agents: its start script is missing on $computer.")
            } else {
                StartResult.Failed("${agent.name} didn't start on $computer.")
            }
            else -> StartResult.Failed("${agent.name} didn't start on $computer." + (values["log"]?.lineSequence()?.lastOrNull { it.isNotBlank() }?.let { " It said: ${it.trim().take(200)}" } ?: ""))
        }
    }

    companion object {
        fun port(agent: Agent): Int = try {
            URI(agent.baseUrl).port.takeIf { it > 0 } ?: agent.kind.defaultPort
        } catch (e: Exception) {
            agent.kind.defaultPort
        }

        /** The name of the agent's start script (`~/.essage/start-<name>.sh`), when setup made one. */
        fun scriptName(agent: Agent): String? = when (agent.kind) {
            AgentKind.ClaudeCode -> "claude-code"
            AgentKind.OpenCode -> "opencode"
            AgentKind.Hermes -> "hermes"
            AgentKind.OpenClaw -> "openclaw"
            AgentKind.OpenAi -> when (port(agent)) {
                11434 -> "ollama"
                1234 -> "lmstudio"
                else -> null
            }
        }
    }
}
