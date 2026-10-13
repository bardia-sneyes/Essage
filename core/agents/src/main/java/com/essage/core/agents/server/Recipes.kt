package com.essage.core.agents.server

/**
 * The shell scripts that set agents up on the user's computer and keep them running.
 *
 * Every script is POSIX sh for Linux and macOS, run as `sh -c '<script>'` so the account's own
 * shell (bash, zsh, fish) only ever sees one single-quoted word. They hold no backslashes, which
 * fish would read differently inside single quotes. Each prints `key=value` lines for the app.
 */
object Recipes {
    /** Essage's folder on the computer, under the account's home. */
    const val DIR = ".essage"

    /** The Node.js Essage downloads when the computer has none new enough, with its checksums. */
    const val NODE_VERSION = "v22.23.3"
    private val NODE_SHA256 = mapOf(
        "linux-x64" to "1084aa36196bba4c3a5e69a1ee388a6e4ff729dad09445fbcd434b28fe3c24af",
        "linux-arm64" to "5ced2d48d1d7198739b7f86804de0171aefb6823b684b12341d3321afc3cb0b2",
        "linux-armv7l" to "8b99058ec6f4e372b9887f8ecb577a292adb132d59e5104356428a758fdb126c",
        "darwin-x64" to "8a677b0219178efd6eb0e475457c4afb452b521a92f6e67845a73bd85727f2a8",
        "darwin-arm64" to "23b25245dcfb9af7262f8ff142e9e2e0af025368117329e7a7458a51e5922f53",
    )

    /** Node's name for this machine (`linux-x64`), or null when Essage can't fetch Node for it. */
    fun nodePlatform(os: String, arch: String): String? {
        val system = when (os.lowercase()) {
            "linux" -> "linux"
            "darwin" -> "darwin"
            else -> return null
        }
        val cpu = when (arch.lowercase()) {
            "x86_64", "amd64" -> "x64"
            "aarch64", "arm64" -> "arm64"
            "armv7l" -> "armv7l"
            else -> return null
        }
        return "$system-$cpu".takeIf { it in NODE_SHA256 }
    }

    /**
     * Downloads Node into `~/.essage/node` and checks it against the pinned checksum. Prints
     * `node=<path>` on success.
     */
    fun installNode(platform: String): String {
        val sha = requireNotNull(NODE_SHA256[platform]) { "No Node build for $platform" }
        val name = "node-$NODE_VERSION-$platform"
        return lines(
            "set -e",
            "cd \"\$HOME\"",
            "mkdir -p $DIR",
            "tmp=\$(mktemp -d)",
            "trap 'rm -rf \"\$tmp\"' EXIT",
            "url=https://nodejs.org/dist/$NODE_VERSION/$name.tar.gz",
            "if command -v curl >/dev/null 2>&1; then curl -fsSL -o \"\$tmp/node.tar.gz\" \"\$url\"; " +
                "else wget -q -O \"\$tmp/node.tar.gz\" \"\$url\"; fi",
            "if command -v sha256sum >/dev/null 2>&1; then sum=\$(sha256sum \"\$tmp/node.tar.gz\" | cut -d ' ' -f 1); " +
                "else sum=\$(shasum -a 256 \"\$tmp/node.tar.gz\" | cut -d ' ' -f 1); fi",
            "if [ \"\$sum\" != $sha ]; then echo error=checksum; exit 1; fi",
            "tar -xzf \"\$tmp/node.tar.gz\" -C \"\$tmp\"",
            "rm -rf $DIR/node",
            "mv \"\$tmp/$name\" $DIR/node",
            "echo node=\$HOME/$DIR/node/bin/node",
        )
    }

    /**
     * Makes sure the bridge's access token exists (keeping one a previous setup made) and prints
     * it as `token=<value>`. [fresh] is used only when there is none yet.
     */
    fun channelToken(fresh: String): String = lines(
        "set -e",
        "umask 077",
        "f=\"\$HOME/.config/essage-channel/token\"",
        "mkdir -p \"\$HOME/.config/essage-channel\"",
        "if [ ! -s \"\$f\" ]; then echo $fresh > \"\$f\"; fi",
        "chmod 600 \"\$f\"",
        "echo token=\$(head -n 1 \"\$f\")",
    )

    /**
     * Registers the bridge with Claude Code for every folder (user scope), replacing an earlier
     * registration, and marks [folder] as trusted so Claude Code starts there without asking.
     */
    fun claudeRegister(node: String, bridge: String, port: Int, folder: String): String = lines(
        ServerScripts.PATH_PREFIX,
        "claude mcp remove --scope user essage >/dev/null 2>&1 || true",
        "claude mcp add --scope user essage -- ${Shell.quote(node)} ${Shell.quote(bridge)} --host 127.0.0.1 --port $port || exit 1",
        // Claude Code keeps per-folder trust in ~/.claude.json; set it the way the dialog would.
        "${Shell.quote(node)} -e " + Shell.quote(
            "const fs=require(\"fs\"),p=require(\"path\"),os=require(\"os\");" +
                "const f=p.join(process.env.CLAUDE_CONFIG_DIR||os.homedir(),\".claude.json\");" +
                "let j={};try{j=JSON.parse(fs.readFileSync(f,\"utf8\"))}catch(e){}" +
                "j.projects=j.projects||{};const d=process.argv[1];" +
                "j.projects[d]=Object.assign({},j.projects[d],{hasTrustDialogAccepted:true});" +
                "fs.writeFileSync(f,JSON.stringify(j,null,2))",
        ) + " ${Shell.quote(folder)}",
        "echo registered=1",
    )

    /**
     * Turns on Hermes Agent's OpenAI-compatible API server in its `.env`, keeping a key set
     * before ([fresh] only when there is none). Prints `key=` and `port=`.
     */
    fun hermesApi(fresh: String): String = lines(
        "set -e",
        "umask 077",
        "h=\"\${HERMES_HOME:-\$HOME/.hermes}\"",
        "mkdir -p \"\$h\"",
        "f=\"\$h/.env\"",
        "touch \"\$f\"",
        "get() { grep \"^\$1=\" \"\$f\" | tail -n 1 | cut -d = -f 2- | tr -d '\"' | tr -d \"'\"; }",
        "key=\$(get API_SERVER_KEY)",
        "[ -n \"\$key\" ] || key=$fresh",
        "port=\$(get API_SERVER_PORT)",
        "[ -n \"\$port\" ] || port=8642",
        "grep -v -e '^API_SERVER_ENABLED=' -e '^API_SERVER_KEY=' \"\$f\" > \"\$f.essage\" || true",
        "echo API_SERVER_ENABLED=true >> \"\$f.essage\"",
        "echo \"API_SERVER_KEY=\$key\" >> \"\$f.essage\"",
        "mv \"\$f.essage\" \"\$f\"",
        "chmod 600 \"\$f\"",
        "echo key=\$key",
        "echo port=\$port",
    )

    /** Restarts a Hermes gateway running as a service whose API server isn't answering yet. */
    fun hermesRestart(port: Int): String = lines(
        ServerScripts.PATH_PREFIX,
        KNOCK,
        "if [ -z \"\$(knock $port)\" ] && hermes gateway status 2>/dev/null | grep -q -i -e 'is running' -e 'active (running)' -e 'running (pid'; then",
        "  hermes gateway restart >/dev/null 2>&1 || true",
        "  sleep 3",
        "fi",
        "exit 0",
    )

    /**
     * Turns on the OpenClaw gateway's OpenAI-compatible endpoint. OpenClaw's docs say the
     * gateway must be stopped to change its settings, so when setting it live fails, the
     * gateway is stopped and started around it.
     */
    fun openClawEnable(): String = lines(
        ServerScripts.PATH_PREFIX,
        "k=gateway.http.endpoints.chatCompletions.enabled",
        "case \"\$(openclaw config get \$k 2>/dev/null)\" in *true*) echo enabled=already; exit 0 ;; esac",
        "if openclaw config set \$k true --strict-json >/dev/null 2>&1; then echo enabled=1; exit 0; fi",
        "openclaw gateway stop >/dev/null 2>&1",
        "openclaw config set \$k true --strict-json || exit 1",
        "openclaw gateway start >/dev/null 2>&1 || true",
        "echo enabled=1",
    )

    /**
     * Prints `token=` with what the OpenClaw gateway accepts as a bearer token: its token or
     * password from `openclaw.json` (JSON5, read leniently) or from the environment file. Nothing
     * when it has no auth. Needs [OPENCLAW_TOKEN_JS] at `~/.essage/openclaw-token.js`.
     */
    fun openClawToken(): String = lines(
        ServerScripts.PATH_PREFIX,
        "s=\"\${OPENCLAW_STATE_DIR:-\$HOME/.openclaw}\"",
        "c=\"\${OPENCLAW_CONFIG_PATH:-\$s/openclaw.json}\"",
        "envget() { [ -f \"\$s/.env\" ] && grep \"^\$1=\" \"\$s/.env\" | tail -n 1 | cut -d = -f 2- | tr -d '\"' | tr -d \"'\"; }",
        "t=\$(envget OPENCLAW_GATEWAY_TOKEN)",
        "[ -n \"\$t\" ] || t=\$(envget OPENCLAW_GATEWAY_PASSWORD)",
        "if [ -z \"\$t\" ] && [ -f \"\$c\" ] && command -v node >/dev/null 2>&1; then",
        "  t=\$(node \"\$HOME/$DIR/openclaw-token.js\" \"\$c\" 2>/dev/null)",
        "fi",
        "[ -n \"\$t\" ] && echo token=\$t",
        "exit 0",
    )

    /**
     * Reads the gateway's token or password out of `openclaw.json`. The file is JSON5, so
     * comments, trailing commas, bare keys and single quotes are turned into JSON first: enough for
     * a config file, without OpenClaw's own parser.
     */
    val OPENCLAW_TOKEN_JS: String = """
        const fs = require('fs')
        let s = fs.readFileSync(process.argv[2], 'utf8')
        s = s.replace(/^\s*\/\/.*$/gm, '')
          .replace(/\/\*[\s\S]*?\*\//g, '')
          .replace(/'((?:[^'\\\n]|\\.)*)'/g, (m, v) => JSON.stringify(v))
          .replace(/([{,]\s*)([A-Za-z_$][\w$]*)\s*:/g, '$1"$2":')
          .replace(/,(\s*[}\]])/g, '$1')
        const auth = ((JSON.parse(s).gateway || {}).auth) || {}
        const v = auth.mode === 'password' ? auth.password : auth.token
        if (typeof v === 'string' && v && !v.startsWith('$')) console.log(v)
    """.trimIndent() + "\n"

    /** How a program is kept running after Essage disconnects. */
    enum class Keep {
        /** In a tmux (or screen) session, for programs that need a terminal (Claude Code). */
        Terminal,

        /** In the background with nohup, for servers. */
        Background,
    }

    /**
     * The script that starts an agent when nothing answers on [port], and waits until something
     * does: saved as `~/.essage/start-<name>.sh`, run at setup and again whenever the phone finds
     * the agent down. [launch] is the command that runs it in the foreground.
     *
     * With [answersDialogs] (Claude Code), the screen is watched while it starts: the folder trust
     * question is answered (Essage already marked the folder trusted), a signed-out Claude Code is
     * reported, and the development channel warning is left on screen for the user to confirm
     * from the phone. Running the script with the argument `confirm` presses Enter on it.
     *
     * Prints `state=` one of running, started, confirm, signed-out, channels-off, no-terminal,
     * exited, timeout, with `log=` lines of what the program last printed when it failed.
     */
    fun start(name: String, port: Int, launch: String, keep: Keep, answersDialogs: Boolean = false, waitSeconds: Int = 60): String {
        val session = "essage-$name"
        val log = "\$HOME/$DIR/logs/$name.log"
        val dialogs = "*'Loading development channels'*|*'trust this folder'*|*'Do you trust'*"
        return lines(
            ServerScripts.PATH_PREFIX,
            KNOCK,
            "if [ -n \"\$(knock $port)\" ]; then echo state=running; exit 0; fi",
            "mkdir -p \"\$HOME/$DIR/logs\"",
            "cd \"\$HOME\"",
            when (keep) {
                Keep.Background -> lines(
                    "alive() { [ -n \"\$pid\" ] && kill -0 \"\$pid\" 2>/dev/null; }",
                    "peek() { tail -n 20 \"$log\" 2>/dev/null; }",
                    "nohup $launch > \"$log\" 2>&1 < /dev/null &",
                    "pid=\$!",
                )
                Keep.Terminal -> lines(
                    "if command -v tmux >/dev/null 2>&1; then",
                    "  alive() { tmux has-session -t $session >/dev/null 2>&1; }",
                    "  peek() { tmux capture-pane -p -t $session 2>/dev/null; }",
                    "  key() { tmux send-keys -t $session Enter; }",
                    "  quit() { tmux kill-session -t $session >/dev/null 2>&1; }",
                    "  new() { tmux new-session -d -s $session -x 160 -y 48 ${Shell.quote(launch)}; }",
                    "elif command -v screen >/dev/null 2>&1; then",
                    "  alive() { screen -ls 2>/dev/null | grep -q $session; }",
                    "  peek() { screen -S $session -X hardcopy \"\$HOME/$DIR/logs/$name.screen\" >/dev/null 2>&1; cat \"\$HOME/$DIR/logs/$name.screen\" 2>/dev/null; }",
                    // A literal carriage return: Enter, without a backslash in the script.
                    "  key() { screen -S $session -X stuff '\r'; }",
                    "  quit() { screen -S $session -X quit >/dev/null 2>&1; }",
                    "  new() { screen -dmS $session $launch; }",
                    "else echo state=no-terminal; exit 4; fi",
                    // A session still showing a start-up question is kept (the user may be about to
                    // confirm it); anything else that isn't answering is started over.
                    "if alive; then case \"\$(peek)\" in $dialogs) ;; *) quit ;; esac; fi",
                    "if ! alive; then new || exit 1; fi",
                )
            },
            "i=0",
            "while [ \$i -lt $waitSeconds ]; do",
            "  if [ -n \"\$(knock $port)\" ]; then echo state=started; exit 0; fi",
            if (answersDialogs) {
                lines(
                    "  p=\$(peek)",
                    "  case \"\$p\" in",
                    "    *'Loading development channels'*) if [ \"\$1\" = confirm ]; then key; set --; sleep 2; else echo state=confirm; exit 2; fi ;;",
                    "    *'trust this folder'*|*'Do you trust'*) key; sleep 1 ;;",
                    "    *'Choose the text style'*|*'Select login method'*|*'Not logged in'*|*'Invalid API key'*|*'Run /login'*) quit; echo state=signed-out; exit 3 ;;",
                    "    *'Channels are not'*) echo state=channels-off; echo \"\$p\" | grep 'Channels are not' | head -n 1 | sed 's/^ */detail=/'; quit; exit 5 ;;",
                    "  esac",
                )
            } else {
                ""
            },
            "  if ! alive; then echo state=exited; peek | tail -n 8 | sed 's/^/log=/'; exit 6; fi",
            "  sleep 1",
            "  i=\$((i+1))",
            "done",
            "echo state=timeout",
            "peek | tail -n 8 | sed 's/^/log=/'",
            "exit 7",
        )
    }

    /** The command that runs [script] (a start script) on the computer, optionally confirming. */
    fun runStart(name: String, confirm: Boolean = false): String =
        "sh \"\$HOME/$DIR/start-$name.sh\"" + if (confirm) " confirm" else ""

    /** `knock <port>` prints `open` when something answers HTTP on that local port (any status). */
    val KNOCK: String = "knock() { if command -v curl >/dev/null 2>&1; then curl -s -o /dev/null -m 2 \"http://127.0.0.1:\$1/\" && echo open; " +
        "elif command -v wget >/dev/null 2>&1; then wget -q -T 2 -t 1 -O /dev/null \"http://127.0.0.1:\$1/\" 2>/dev/null; " +
        "r=\$?; if [ \$r -eq 0 ] || [ \$r -eq 8 ]; then echo open; fi; " +
        "elif command -v node >/dev/null 2>&1; then node -e 'fetch(\"http://127.0.0.1:\"+process.argv[1]+\"/\").then(()=>console.log(\"open\"),()=>0)' \"\$1\"; fi; }"

    /** `key=value` lines of a script's output; later lines win, `log=` lines are collected apart. */
    fun values(output: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        output.lineSequence().forEach { line ->
            val eq = line.indexOf('=')
            if (eq > 0) {
                val key = line.substring(0, eq).trim()
                val value = line.substring(eq + 1).trimEnd()
                if (key == "log") map["log"] = (map["log"]?.let { "$it\n" }.orEmpty()) + value else map[key] = value
            }
        }
        return map
    }

    private fun lines(vararg parts: String): String = parts.filter { it.isNotEmpty() }.joinToString("\n")
}
