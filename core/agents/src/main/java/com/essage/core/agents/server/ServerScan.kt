package com.essage.core.agents.server

/**
 * What Essage finds on a computer: its system, the tools setup needs, and which agents are
 * installed or already answering on their usual ports.
 */
data class ScanResult(
    val os: String,
    val arch: String,
    val hostname: String,
    val home: String,
    /** `node --version`, when Node 18 or newer is there (Essage's own copy counts). */
    val node: String?,
    val hasTmux: Boolean,
    val hasScreen: Boolean,
    val hasCurl: Boolean,
    val hasWget: Boolean,
    /** Program name -> where it is (`claude`, `opencode`, `hermes`, `openclaw`, `ollama`, `lms`). */
    val programs: Map<String, String>,
    /** `claude --version`, when Claude Code is there. */
    val claudeVersion: String?,
    /** Where `node` is, when [node] is set. */
    val nodePath: String? = null,
    /** Program name -> the first line of its `--version`, for the agents that have one. */
    val versions: Map<String, String> = emptyMap(),
    /** Local ports that answered an HTTP request. */
    val openPorts: Set<Int>,
) {
    val isMac: Boolean get() = os.equals("Darwin", ignoreCase = true)

    /** Something that keeps a program running after Essage disconnects. */
    val canKeepRunning: Boolean get() = hasTmux || hasScreen

    fun has(program: String): Boolean = programs.containsKey(program)

    companion object {
        /** Ports the scan knocks on: Ollama, LM Studio, OpenCode, Hermes, OpenClaw, the Claude Code bridge, vLLM, llama.cpp (new and old). */
        val PORTS = listOf(11434, 1234, 4096, 8642, 18789, 8790, 8000, 9931, 8080)

        val PROGRAMS = listOf("claude", "opencode", "hermes", "openclaw", "ollama", "lms")

        /** Reads the `key=value` lines [script] prints. */
        fun parse(output: String): ScanResult {
            val values = HashMap<String, String>()
            output.lineSequence().forEach { line ->
                val eq = line.indexOf('=')
                if (eq > 0) values[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
            }
            val node = values["node"]?.takeIf { it.isNotEmpty() }?.takeIf { nodeMajor(it) >= MIN_NODE }
            return ScanResult(
                os = values["os"].orEmpty(),
                arch = values["arch"].orEmpty(),
                hostname = values["hostname"].orEmpty(),
                home = values["home"].orEmpty(),
                node = node,
                hasTmux = !values["tmux"].isNullOrEmpty(),
                hasScreen = !values["screen"].isNullOrEmpty(),
                hasCurl = !values["curl"].isNullOrEmpty(),
                hasWget = !values["wget"].isNullOrEmpty(),
                programs = PROGRAMS.mapNotNull { name -> values["bin.$name"]?.takeIf { it.isNotEmpty() }?.let { name to it } }.toMap(),
                claudeVersion = values["claude.version"]?.takeIf { it.isNotEmpty() }?.let(::shortVersion),
                openPorts = PORTS.filter { values["port.$it"] == "open" }.toSet(),
                nodePath = values["node.path"]?.takeIf { node != null && it.isNotEmpty() },
                versions = PROGRAMS.mapNotNull { name -> values["version.$name"]?.let(::shortVersion)?.let { name to it } }.toMap(),
            )
        }

        private val VERSION = Regex("\\d+\\.\\d+(\\.\\d+)?")

        /** "Hermes Agent v0.21.7+756.ge06 (2026.9.24) · stable" -> "0.21.7": what a row has room for. */
        fun shortVersion(line: String): String? = VERSION.find(line)?.value ?: line.trim().take(24).takeIf { it.isNotEmpty() }

        fun nodeMajor(version: String): Int = version.trim().removePrefix("v").substringBefore('.').toIntOrNull() ?: 0

        const val MIN_NODE = 18
    }
}

/** The scripts Essage runs on the computer. POSIX sh, for Linux and macOS alike. */
object ServerScripts {
    /**
     * Folders programs are often installed to that a non-interactive SSH shell leaves off PATH
     * (npm's global folder, Claude Code's and OpenCode's installers, Homebrew, nvm, Essage's own
     * Node). Every script starts with it.
     */
    val PATH_PREFIX: String = listOf(
        "\$HOME/.essage/node/bin",
        "\$HOME/.local/bin",
        "\$HOME/.claude/local",
        "\$HOME/.opencode/bin",
        "\$HOME/.npm-global/bin",
        "\$HOME/.bun/bin",
        "\$HOME/.cargo/bin",
        "\$HOME/.lmstudio/bin",
        "\$HOME/.hermes/bin",
        "\$HOME/.openclaw/bin",
        "/opt/homebrew/bin",
        "/usr/local/bin",
    ).joinToString(":", prefix = "export PATH=\"", postfix = ":\$PATH\"") +
        "; for d in \"\$HOME\"/.nvm/versions/node/*/bin; do [ -d \"\$d\" ] && PATH=\"\$d:\$PATH\"; done; export PATH"

    /** Prints the `key=value` lines [ScanResult.parse] reads. */
    val scan: String = buildString {
        appendLine(PATH_PREFIX)
        appendLine("echo \"os=\$(uname -s)\"")
        appendLine("echo \"arch=\$(uname -m)\"")
        appendLine("echo \"hostname=\$(hostname 2>/dev/null)\"")
        appendLine("echo \"home=\$HOME\"")
        appendLine("command -v node >/dev/null 2>&1 && echo \"node=\$(node --version 2>/dev/null)\" && echo \"node.path=\$(command -v node)\"")
        for (tool in listOf("tmux", "screen", "curl", "wget")) {
            appendLine("echo \"$tool=\$(command -v $tool 2>/dev/null)\"")
        }
        for (program in ScanResult.PROGRAMS) {
            appendLine("echo \"bin.$program=\$(command -v $program 2>/dev/null)\"")
        }
        appendLine("command -v claude >/dev/null 2>&1 && echo \"claude.version=\$(claude --version 2>/dev/null | head -n 1)\"")
        for (program in listOf("opencode", "openclaw", "hermes", "ollama")) {
            appendLine("command -v $program >/dev/null 2>&1 && echo \"version.$program=\$($program --version 2>/dev/null < /dev/null | head -n 1)\"")
        }
        // A port is open when something answers HTTP there (any status).
        appendLine(Recipes.KNOCK)
        for (port in ScanResult.PORTS) appendLine("echo \"port.$port=\$(knock $port)\"")
        append("exit 0")
    }
}
