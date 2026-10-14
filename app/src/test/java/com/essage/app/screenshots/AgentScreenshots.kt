package com.essage.app.screenshots

import androidx.compose.runtime.remember
import com.essage.app.agents.AgentChatContent
import com.essage.app.agents.AgentChatState
import com.essage.app.agents.AgentEditorContent
import com.essage.app.agents.AgentForm
import com.essage.app.agents.AgentsContent
import com.essage.app.agents.TestState
import com.essage.app.inbox.InboxContent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.LinkState
import com.essage.core.agents.ProbeResult
import com.essage.core.designsystem.component.EssageSnackbarHostState
import org.junit.Test
import org.robolectric.annotation.Config

class AgentScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    @Test
    fun claudeChat() = snap("agent-chat-claude") {
        AgentChatContent(
            AgentChatState(agent = AgentFakes.claude, entries = AgentFakes.claudeEntries, link = LinkState.Online, busy = false),
        )
    }

    @Test
    fun streaming() = snap("agent-chat-streaming", advanceMillis = 1_500) {
        AgentChatContent(
            AgentChatState(
                agent = AgentFakes.llama,
                entries = AgentFakes.llamaEntries,
                streaming = AgentFakes.llamaStreaming,
                busy = true,
            ),
        )
    }

    @Test
    fun working() = snap("agent-chat-working", advanceMillis = 1_500) {
        AgentChatContent(
            AgentChatState(agent = AgentFakes.claude, entries = AgentFakes.waitingEntries, link = LinkState.Online, busy = true),
        )
    }

    @Test
    fun empty() = snap("agent-chat-empty") {
        AgentChatContent(AgentChatState(agent = AgentFakes.muse, entries = emptyList()))
    }

    @Test
    fun offline() = snap("agent-chat-offline", advanceMillis = 1_500) {
        AgentChatContent(
            AgentChatState(
                agent = AgentFakes.claude,
                entries = AgentFakes.offlineEntries,
                link = LinkState.Offline("Couldn't reach studio.tail1234.ts.net. Is Tailscale on, on this phone?"),
            ),
        )
    }

    @Test
    fun stopped() = snap("agent-chat-stopped", advanceMillis = 1_500) {
        AgentChatContent(
            AgentChatState(
                agent = AgentFakes.claudeOnStudio,
                entries = AgentFakes.claudeEntries,
                link = LinkState.Stopped("studio"),
                computer = "studio",
            ),
        )
    }

    @Test
    fun openCodeEmpty() = snap("agent-chat-opencode-empty") {
        AgentChatContent(AgentChatState(agent = AgentFakes.openCode, entries = emptyList(), computer = "studio"))
    }

    @Test
    fun persianRtl() = snap("agent-chat-rtl", rtl = true) {
        AgentChatContent(
            AgentChatState(agent = AgentFakes.claude, entries = AgentFakes.claudeEntries, link = LinkState.Online),
        )
    }

    @Test
    fun largestText() = snap("agent-chat-largest-text", fontScale = 1.3f, textScale = 1.15f) {
        AgentChatContent(
            AgentChatState(agent = AgentFakes.claude, entries = AgentFakes.claudeEntries, link = LinkState.Online),
        )
    }

    @Test
    fun settingsList() = snap("agents-settings") {
        AgentsContent(
            agents = listOf(AgentFakes.claudeOnStudio, AgentFakes.openCode, AgentFakes.hermes, AgentFakes.llama),
            computers = listOf(AgentFakes.studio),
            background = true,
            onBackgroundChange = {},
            onBack = {},
            onOpenAgent = {},
            onAddAgent = {},
            onSetUpComputer = {},
        )
    }

    @Test
    fun settingsEmpty() = snap("agents-settings-empty") {
        AgentsContent(agents = emptyList(), computers = emptyList(), background = false, onBackgroundChange = {}, onBack = {}, onOpenAgent = {}, onAddAgent = {}, onSetUpComputer = {})
    }

    @Test
    @Config(qualifiers = TALL)
    fun editorClaude() = snap("agent-editor-claude") {
        AgentEditorContent(
            isNew = true,
            form = AgentForm(kind = AgentKind.ClaudeCode, address = "studio.tail1234.ts.net:8790", token = "secret-token"),
            test = TestState.Done(ProbeResult.Ok(session = "5f1c9a2e-77aa-4c1b-9b0e-1234567890ab")),
            models = emptyList(),
        )
    }

    @Test
    @Config(qualifiers = TALL)
    fun editorOpenAi() = snap("agent-editor-openai") {
        AgentEditorContent(
            isNew = false,
            form = AgentForm(kind = AgentKind.OpenAi, name = "Llama", address = "http://100.101.102.103:11434", hasSavedToken = false, model = "llama3.2", systemPrompt = "Answer briefly."),
            test = TestState.Done(ProbeResult.Ok(models = listOf("llama3.2", "qwen2.5:14b", "mistral-nemo"))),
            models = listOf("llama3.2", "qwen2.5:14b", "mistral-nemo"),
            onDelete = {},
        )
    }

    @Test
    fun editorFailed() = snap("agent-editor-failed") {
        AgentEditorContent(
            isNew = true,
            form = AgentForm(kind = AgentKind.OpenClaw, address = "example.com:18789"),
            test = TestState.Done(
                ProbeResult.Failed(
                    "example.com isn't on your tailnet (93.184.216.34). Essage only talks to agents over Tailscale: use the machine's 100.x address or its MagicDNS name.",
                ),
            ),
            models = emptyList(),
        )
    }

    @Test
    fun inboxWithAgents() = snap("inbox-agents") {
        InboxContent(
            state = Fakes.inboxPopulated,
            snackbar = remember { EssageSnackbarHostState() },
            onOpenConversation = {},
            onNewMessage = {},
            onOpenSettings = {},
            onOpenSearch = {},
            onOpenArchived = {},
            onSelectFilter = {},
            onLongPress = {},
            onArchive = {},
            onDelete = {},
            agents = AgentFakes.threads,
        )
    }

    @Test
    fun inboxAgentsOnly() = snap("inbox-agents-only") {
        InboxContent(
            state = Fakes.inboxPopulated,
            snackbar = remember { EssageSnackbarHostState() },
            onOpenConversation = {},
            onNewMessage = {},
            onOpenSettings = {},
            onOpenSearch = {},
            onOpenArchived = {},
            onSelectFilter = {},
            onLongPress = {},
            onArchive = {},
            onDelete = {},
            agents = AgentFakes.threads,
            agentsOnly = true,
        )
    }
}
