package com.essage.app.screenshots

import com.essage.app.agents.ComputerSetupContent
import com.essage.app.agents.SetupItem
import com.essage.app.agents.SetupStage
import com.essage.core.agents.AgentKind
import com.essage.core.agents.server.Offer
import com.essage.core.agents.server.SetupOutcome
import com.essage.core.agents.server.SetupStep
import org.junit.Test
import org.robolectric.annotation.Config

class ComputerSetupScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private val claude = Offer("claude", AgentKind.ClaudeCode, "Claude Code", Offer.State.Ready, detail = "2.3.1")
    private val openCode = Offer("opencode", AgentKind.OpenCode, "OpenCode", Offer.State.Ready, detail = "1.4.0")
    private val hermes = Offer("hermes", AgentKind.Hermes, "Hermes", Offer.State.Running, detail = "0.9.2")
    private val ollama = Offer("ollama", AgentKind.OpenAi, "Ollama", Offer.State.Running, port = 11434)
    private val openClaw = Offer("openclaw", AgentKind.OpenClaw, "OpenClaw", Offer.State.Missing)
    private val lmStudio = Offer("lmstudio", AgentKind.OpenAi, "LM Studio", Offer.State.Missing, port = 1234)
    private val offers = listOf(claude, openCode, hermes, ollama, openClaw, lmStudio)

    @androidx.compose.runtime.Composable
    private fun Setup(stage: SetupStage, items: List<SetupItem> = emptyList(), error: String? = null, password: String = "") {
        ComputerSetupContent(
                stage = stage,
                host = "studio",
                user = "me",
                password = password,
                error = error,
                computerName = "studio",
                offers = offers,
                existing = setOf("ollama"),
                selected = setOf("claude", "opencode", "hermes"),
                folder = "~/Essage",
                items = items,
                isMac = true,
            )
    }

    @Test
    fun address() = snap("setup-address") { Setup(SetupStage.Address) }

    @Test
    fun checkLink() = snap("setup-check", advanceMillis = 1_500) {
        Setup(SetupStage.SigningIn("https://login.tailscale.com/a/1f2e3d4c5b6a"))
    }

    @Test
    fun password() = snap("setup-password") { Setup(SetupStage.Password, password = "hunter2") }

    @Test
    @Config(qualifiers = TALL)
    fun choose() = snap("setup-choose") { Setup(SetupStage.Choose) }

    @Test
    @Config(qualifiers = TALL)
    fun working() = snap("setup-working", advanceMillis = 1_500) {
        Setup(
            SetupStage.Working,
            items = listOf(
                SetupItem(
                    claude,
                    steps = listOf(
                        SetupStep("claude", SetupStep.Kind.Node, SetupStep.State.Done),
                        SetupStep("claude", SetupStep.Kind.Channel, SetupStep.State.Done),
                        SetupStep("claude", SetupStep.Kind.Start, SetupStep.State.Done),
                        SetupStep("claude", SetupStep.Kind.Confirm, SetupStep.State.Running),
                    ),
                    outcome = SetupOutcome.NeedsConfirm(claude, 8790, "token"),
                ),
                SetupItem(
                    openCode,
                    steps = listOf(
                        SetupStep("opencode", SetupStep.Kind.Prepare, SetupStep.State.Done),
                        SetupStep("opencode", SetupStep.Kind.Start, SetupStep.State.Running),
                    ),
                ),
                SetupItem(hermes),
            ),
        )
    }

    @Test
    @Config(qualifiers = TALL)
    fun done() = snap("setup-done") {
        Setup(
            SetupStage.Done,
            items = listOf(
                SetupItem(claude, outcome = SetupOutcome.Ready(claude, "Claude Code", 8790, "t"), agentId = 1),
                SetupItem(openCode, outcome = SetupOutcome.Ready(openCode, "OpenCode", 4196, "p", note = "OpenCode has no model provider yet. Run opencode auth login on studio."), agentId = 2),
                SetupItem(hermes, outcome = SetupOutcome.Failed(hermes, "Hermes didn't start in time.", "gateway: port 8642 in use")),
            ),
        )
    }
}
