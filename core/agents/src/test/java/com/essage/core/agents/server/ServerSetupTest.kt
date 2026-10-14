package com.essage.core.agents.server

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * Setting agents up against a real sshd and account (see [SshLinkTest]): ESSAGE_SSH_TEST =
 * `host:port:user:password`. The account needs tmux, and `/opt/claude-code/bin/claude` for the
 * signed-out case.
 */
class ServerSetupTest {
    private val config = System.getenv("ESSAGE_SSH_TEST")?.split(':')

    private fun link(): SshLink {
        assumeTrue("ESSAGE_SSH_TEST not set", config != null && config.size == 4)
        val (host, port, user, password) = config!!
        return SshLink.open(SshTarget(host, user, port.toInt()), listOf(SshAuth.Password(password)), null, allowLocal = true)
    }

    private val bridge = { File("src/main/assets/agents/essage-channel.mjs").readBytes() }

    /**
     * A stand-in for Claude Code: real `claude mcp` commands, and a session that shows the
     * development channel warning, waits for Enter, then runs the registered channel server.
     */
    private val fakeClaude = """
        #!/bin/sh
        if [ "${'$'}1" = mcp ]; then exec /opt/claude-code/bin/claude "${'$'}@"; fi
        if [ "${'$'}1" = --version ]; then echo "2.1.296 (Claude Code)"; exit 0; fi
        echo "WARNING: Loading development channels"
        echo "I am using this for local development"
        read answer
        cmd=${'$'}(node -e 'const j=require(require("os").homedir()+"/.claude.json");const s=j.mcpServers.essage;console.log([s.command,...s.args].join(" "))')
        tail -f /dev/null | ${'$'}cmd
    """.trimIndent() + "\n"

    @Test
    fun claudeCodeIsSetUpAfterTheUserConfirms() {
        val link = link()
        link.sh("rm -rf ~/.essage ~/.config/essage-channel ~/EssageTest; tmux kill-session -t essage-claude-code 2>/dev/null; mkdir -p ~/.local/bin; rm -f ~/.local/bin/claude")
        link.write(link.sh("echo \$HOME").out.trim() + "/.local/bin/claude", fakeClaude.toByteArray(), "755")
        val scan = ScanResult.parse(link.sh(ServerScripts.scan).out)
        val setup = ServerSetup(link, scan, bridge, allowLocal = true)
        val offer = setup.offers().first { it.id == ServerSetup.ID_CLAUDE }
        assertEquals(Offer.State.Ready, offer.state)

        val steps = mutableListOf<SetupStep>()
        val first = setup.setUp(offer, "~/EssageTest") { steps += it; println(it) }
        assertTrue("$first", first is SetupOutcome.NeedsConfirm)
        val done = setup.confirmClaude(first as SetupOutcome.NeedsConfirm) { steps += it; println(it) }
        assertTrue("$done", done is SetupOutcome.Ready)
        val token = (done as SetupOutcome.Ready).token!!
        assertEquals(token, link.sh("cat ~/.config/essage-channel/token").out.trim())
        assertTrue(link.sh("cat ~/.claude.json").out.contains("hasTrustDialogAccepted"))

        // Running again finds it up and keeps the same token.
        val again = setup.setUp(offer, "~/EssageTest") { println(it) }
        assertTrue("$again", again is SetupOutcome.Ready)
        assertEquals(token, (again as SetupOutcome.Ready).token)
        link.sh("tmux kill-session -t essage-claude-code")
        link.close()
    }

    @Test
    fun signedOutClaudeCodeIsReported() {
        val link = link()
        link.sh("tmux kill-session -t essage-claude-code 2>/dev/null; mkdir -p ~/.local/bin && ln -sf /opt/claude-code/bin/claude ~/.local/bin/claude")
        val scan = ScanResult.parse(link.sh(ServerScripts.scan).out)
        val setup = ServerSetup(link, scan, bridge, allowLocal = true)
        val outcome = setup.setUp(setup.offers().first { it.id == ServerSetup.ID_CLAUDE }, "~/EssageTest") { println(it) }
        assertTrue("$outcome", outcome is SetupOutcome.Failed && outcome.message.contains("isn't signed in"))
        link.close()
    }

    /**
     * OpenCode, Hermes and OpenClaw as the test account has them (ESSAGE_REAL_AGENTS set up):
     * OpenCode gets Essage's own server, Hermes and OpenClaw are already running.
     */
    @Test
    fun otherAgentsAreSetUp() {
        assumeTrue("ESSAGE_REAL_AGENTS not set", System.getenv("ESSAGE_REAL_AGENTS") != null)
        val link = link()
        // OpenClaw needs Node 24, which this account keeps off its PATH.
        link.sh("pkill -f 'opencode serve --port 4196' 2>/dev/null; rm -f ~/.essage/opencode.password; mkdir -p ~/.local/bin")
        link.write(
            link.sh("echo \$HOME").out.trim() + "/.local/bin/openclaw",
            "#!/bin/sh\nPATH=\"\$HOME/.local/node24/bin:\$PATH\" exec \"\$HOME/.openclaw-npm/bin/openclaw\" \"\$@\"\n".toByteArray(),
            "755",
        )
        val scan = ScanResult.parse(link.sh(ServerScripts.scan).out)
        val setup = ServerSetup(link, scan, bridge, allowLocal = true)
        val offers = setup.offers().associateBy { it.id }
        for (id in listOf("opencode", "hermes", "openclaw")) {
            val offer = offers.getValue(id)
            assertTrue("$offer", offer.canSetUp)
            val outcome = setup.setUp(offer, "~/EssageTest") { println(it) }
            println(outcome)
            assertTrue("$outcome", outcome is SetupOutcome.Ready)
            assertTrue((outcome as SetupOutcome.Ready).token!!.length >= 16)
        }
        // Setting OpenCode up again keeps its password and finds it running.
        val first = link.sh("cat ~/.essage/opencode.password").out.trim()
        val again = setup.setUp(offers.getValue("opencode"), "~/EssageTest") {}
        assertEquals(first, (again as SetupOutcome.Ready).token)
        link.close()
    }

    @Test
    fun portableNodeIsDownloadedAndChecked() {
        val link = link()
        link.sh("rm -rf ~/.essage/node")
        val result = link.sh(Recipes.installNode("linux-x64"), timeoutSeconds = 300)
        assertTrue(result.err, result.ok)
        val node = Recipes.values(result.out)["node"]!!
        assertEquals(Recipes.NODE_VERSION, link.sh("$node --version").out.trim())
        link.close()
    }

    @Test
    fun scriptsHaveNoBackslashes() {
        // fish reads backslashes inside single quotes, so the scripts must not have any.
        val scripts = listOf(
            ServerScripts.scan,
            Recipes.installNode("linux-x64"),
            Recipes.channelToken("abc"),
            Recipes.claudeRegister("/n/node", "/b.mjs", 8790, "/home/a/Essage"),
            Recipes.start("x", 1, "sh /a/run.sh", Recipes.Keep.Background),
            Recipes.hermesApi("abc"),
            Recipes.hermesRestart(8642),
            Recipes.openClawEnable(),
            Recipes.openClawToken(),
        )
        scripts.forEach { assertTrue(it, '\\' !in it) }
    }
}
