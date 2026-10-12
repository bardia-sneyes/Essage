package com.essage.app.agents

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.util.copyPlain
import com.essage.core.agents.AgentDraft
import com.essage.core.agents.AgentHub
import com.essage.core.agents.AgentKind
import com.essage.core.agents.AgentStore
import com.essage.core.agents.ProbeResult
import com.essage.core.agents.TailnetGuard
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the add / edit form holds. */
data class AgentForm(
    val kind: AgentKind = AgentKind.ClaudeCode,
    val name: String = "",
    val address: String = "",
    /** Typed here; empty keeps a saved token when editing. */
    val token: String = "",
    val hasSavedToken: Boolean = false,
    val model: String = "",
    val systemPrompt: String = "",
)

sealed interface TestState {
    data object Idle : TestState
    data object Running : TestState
    data class Done(val result: ProbeResult) : TestState
}

class AgentEditorViewModel(
    private val agentId: Long?,
    private val store: AgentStore,
    private val hub: AgentHub,
) : ViewModel() {
    var form by mutableStateOf(AgentForm())
        private set
    var loaded by mutableStateOf(agentId == null)
        private set
    var test by mutableStateOf<TestState>(TestState.Idle)
        private set
    var models by mutableStateOf<List<String>>(emptyList())
        private set
    private var testJob: Job? = null

    init {
        if (agentId != null) {
            viewModelScope.launch {
                val agent = withContext(Dispatchers.IO) { store.agent(agentId) }
                if (agent != null) {
                    form = AgentForm(
                        kind = agent.kind,
                        name = agent.name,
                        address = agent.baseUrl,
                        hasSavedToken = agent.hasToken,
                        model = agent.model,
                        systemPrompt = agent.systemPrompt,
                    )
                }
                loaded = true
            }
        }
    }

    fun edit(change: (AgentForm) -> AgentForm) {
        val before = form
        form = change(form)
        // A different server makes the last test meaningless.
        if (before.kind != form.kind || before.address != form.address || before.token != form.token) {
            testJob?.cancel()
            test = TestState.Idle
            if (before.kind != form.kind) models = emptyList()
        }
    }

    /** The address as it will be saved, or null with what's wrong. */
    fun resolvedAddress(): Pair<String?, String?> {
        val normalized = TailnetGuard.normalize(form.address)
            ?: return null to "Type the computer's address, like my-mac or 100.101.102.103."
        return withDefaultPort(normalized, form.kind) to null
    }

    fun runTest(onError: (String) -> Unit) {
        val (address, problem) = resolvedAddress()
        if (address == null) {
            onError(problem.orEmpty())
            return
        }
        testJob?.cancel()
        test = TestState.Running
        testJob = viewModelScope.launch {
            val token = form.token.ifBlank { if (agentId != null && form.hasSavedToken) withContext(Dispatchers.IO) { store.token(agentId) } else null }
            val result = hub.probe(form.kind, address, token)
            if (result is ProbeResult.Ok && result.models.isNotEmpty()) {
                models = result.models
                if (form.model.isBlank() && form.kind == AgentKind.OpenAi) form = form.copy(model = result.models.first())
            }
            test = TestState.Done(result)
        }
    }

    fun save(onSaved: (Long) -> Unit, onError: (String) -> Unit) {
        val (address, problem) = resolvedAddress()
        if (address == null) {
            onError(problem.orEmpty())
            return
        }
        val draft = AgentDraft(
            name = form.name.trim().ifBlank { form.kind.defaultName },
            kind = form.kind,
            baseUrl = address,
            model = if (form.kind.usesModel) form.model.trim() else "",
            systemPrompt = if (form.kind == AgentKind.OpenAi) form.systemPrompt.trim() else "",
        )
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) {
                if (agentId == null) {
                    store.add(draft, form.token.ifBlank { null })
                } else {
                    store.update(agentId, draft, form.token.ifBlank { null })
                    agentId
                }
            }
            hub.refresh()
            onSaved(id)
        }
    }

    fun delete(onDone: () -> Unit) {
        val id = agentId ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.delete(id) }
            hub.refresh()
            onDone()
        }
    }
}

/** An address typed without a port gets the kind's usual one (an https MagicDNS name keeps 443). */
internal fun withDefaultPort(address: String, kind: AgentKind): String {
    if (!address.startsWith("http://")) return address
    val rest = address.removePrefix("http://")
    val authority = rest.substringBefore('/')
    val hasPort = if (authority.startsWith("[")) authority.contains("]:") else authority.contains(':')
    if (hasPort) return address
    val path = rest.removePrefix(authority)
    return "http://$authority:${kind.defaultPort}$path"
}

@Composable
fun AgentEditorScreen(
    agentId: Long?,
    onBack: () -> Unit,
    /** After saving: the new agent's chat when it was just added. */
    onSaved: (id: Long, isNew: Boolean) -> Unit,
    onDeleted: () -> Unit,
) {
    val app = LocalContext.current.essageApp
    val context = LocalContext.current
    val viewModel: AgentEditorViewModel = viewModel(key = "agent-editor-$agentId") {
        AgentEditorViewModel(agentId, app.agentStore, app.agents)
    }
    val snackbar = remember { EssageSnackbarHostState() }
    val haptics = rememberEssageHaptics()
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(error) {
        val message = error ?: return@LaunchedEffect
        snackbar.show(message, durationMillis = EssageSnackbarHostState.LONG_MILLIS, tone = SnackbarTone.Danger)
        error = null
    }

    AgentEditorContent(
        isNew = agentId == null,
        form = viewModel.form,
        test = viewModel.test,
        models = viewModel.models,
        snackbar = snackbar,
        onBack = onBack,
        onChange = viewModel::edit,
        onTest = {
            haptics.press()
            viewModel.runTest { error = it }
        },
        onSave = {
            viewModel.save(
                onSaved = { id ->
                    haptics.confirm()
                    onSaved(id, agentId == null)
                },
                onError = { error = it },
            )
        },
        onDelete = if (agentId != null) ({ confirmDelete = true }) else null,
        onCopy = { text ->
            copyPlain(context, text, "command")
            haptics.confirm()
        },
    )

    if (confirmDelete) {
        ConfirmDialog(
            title = "Remove ${viewModel.form.name.ifBlank { "this agent" }}?",
            message = "Its chat is deleted from this phone. Nothing changes on the computer it runs on.",
            confirmLabel = "Remove",
            onConfirm = {
                confirmDelete = false
                viewModel.delete(onDeleted)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentEditorContent(
    isNew: Boolean,
    form: AgentForm,
    test: TestState,
    models: List<String>,
    snackbar: EssageSnackbarHostState = remember { EssageSnackbarHostState() },
    onBack: () -> Unit = {},
    onChange: ((AgentForm) -> AgentForm) -> Unit = {},
    onTest: () -> Unit = {},
    onSave: () -> Unit = {},
    onDelete: (() -> Unit)? = null,
    onCopy: (String) -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    LargeTitleScaffold(
        title = if (isNew) "Add agent" else form.name.ifBlank { "Agent" },
        onBack = onBack,
        imeAware = true,
        overlay = { EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        item(key = "kind") {
            Section(stagger, "kind", 1, "Kind") {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                    verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                ) {
                    AgentKind.entries.forEach { kind ->
                        Tag(
                            text = kind.label,
                            selected = form.kind == kind,
                            glyph = agentGlyph(kind),
                            onClick = { onChange { it.copy(kind = kind) } },
                        )
                    }
                }
                Muted(kindBlurb(form.kind), Modifier.padding(start = spacing.xs, end = spacing.xs, top = spacing.s))
            }
        }
        item(key = "connection") {
            Section(stagger, "connection", 2, "Connection") {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                    FieldLabel("Name")
                    EssageTextField(
                        value = form.name,
                        onValueChange = { v -> onChange { it.copy(name = v) } },
                        placeholder = form.kind.defaultName,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FieldLabel("Address")
                    EssageTextField(
                        value = form.address,
                        onValueChange = { v -> onChange { it.copy(address = v) } },
                        placeholder = addressHint(form.kind),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next, autoCorrectEnabled = false),
                        textStyle = EssageTheme.typography.mono.copy(fontSize = EssageTheme.typography.body.fontSize * 0.92f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FieldLabel(if (form.kind == AgentKind.OpenAi) "API key (optional)" else "Token")
                    EssageTextField(
                        value = form.token,
                        onValueChange = { v -> onChange { it.copy(token = v) } },
                        placeholder = if (form.hasSavedToken) "Saved. Type to replace it" else tokenHint(form.kind),
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (form.kind.usesModel) {
                        FieldLabel("Model")
                        EssageTextField(
                            value = form.model,
                            onValueChange = { v -> onChange { it.copy(model = v) } },
                            placeholder = form.kind.defaultModel.ifBlank { "llama3.2" },
                            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (models.isNotEmpty()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                            ) {
                                models.take(24).forEach { model ->
                                    Tag(text = model, selected = form.model == model, onClick = { onChange { it.copy(model = model) } })
                                }
                            }
                        }
                    }
                    if (form.kind == AgentKind.OpenAi) {
                        FieldLabel("Instructions (optional)")
                        EssageTextField(
                            value = form.systemPrompt,
                            onValueChange = { v -> onChange { it.copy(systemPrompt = v) } },
                            placeholder = "How it should answer, sent before every chat",
                            singleLine = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 88.dp),
                        )
                    }
                }
            }
        }
        item(key = "test") {
            Section(stagger, "test", 3) {
                Column(
                    Modifier.padding(top = spacing.l),
                    verticalArrangement = Arrangement.spacedBy(spacing.m),
                ) {
                    TestResult(test)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                        EssageButton(
                            text = if (test == TestState.Running) "Testing…" else "Test connection",
                            style = EssageButtonStyle.Outline,
                            enabled = test != TestState.Running && form.address.isNotBlank(),
                            onClick = onTest,
                            modifier = Modifier.weight(1f),
                        )
                        EssageButton(
                            text = if (isNew) "Add agent" else "Save",
                            style = EssageButtonStyle.Accent,
                            enabled = form.address.isNotBlank(),
                            onClick = onSave,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        item(key = "setup") {
            Section(stagger, "setup", 4, "Set up on your computer") {
                GroupCard {
                    Column(
                        Modifier.padding(spacing.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(spacing.m),
                    ) {
                        setupSteps(form.kind).forEach { step ->
                            Text(step.text, style = EssageTheme.typography.body)
                            step.command?.let { Command(it, onCopy) }
                        }
                    }
                }
            }
        }
        if (onDelete != null) {
            item(key = "delete") {
                Section(stagger, "delete", 5) {
                    EssageButton(
                        text = "Remove agent",
                        style = EssageButtonStyle.Outline,
                        onClick = onDelete,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = spacing.xl),
                    )
                    Text(
                        text = "Agents can't read or send your texts.",
                        style = EssageTheme.typography.caption,
                        color = colors.contentMuted,
                        modifier = Modifier.padding(start = spacing.xs, top = spacing.s),
                    )
                }
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    val type = EssageTheme.typography
    Text(
        text = text,
        style = type.label.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
        color = EssageTheme.colors.contentMuted,
        modifier = Modifier.padding(start = EssageTheme.spacing.xs, top = EssageTheme.spacing.xs),
    )
}

@Composable
private fun TestResult(test: TestState) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = EssageTheme.shapes.m
    val done = test as? TestState.Done
    AnimatedVisibility(
        visible = done != null,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        val result = done?.result ?: return@AnimatedVisibility
        val ok = result is ProbeResult.Ok
        val tint = if (ok) colors.content else colors.danger
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(tint.copy(alpha = if (colors.isDark) 0.1f else 0.06f))
                .border(1.dp, tint.copy(alpha = 0.3f), shape)
                .padding(spacing.cardPadding)
                .semantics { liveRegion = LiveRegionMode.Polite },
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
            verticalAlignment = Alignment.Top,
        ) {
            Glyph(if (ok) GlyphType.Check else GlyphType.Close, size = 20.dp, color = tint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (ok) "Connected" else "Couldn't connect", style = EssageTheme.typography.bodyStrong, color = tint)
                Text(
                    text = when (result) {
                        is ProbeResult.Ok -> when (val session = result.session) {
                            null -> if (result.models.isNotEmpty()) {
                                "It offers ${result.models.size} model${if (result.models.size == 1) "" else "s"}. Pick one below the model field."
                            } else {
                                "The server answered and accepted the token."
                            }
                            else -> "Claude Code is listening. Session ${session.take(8)}."
                        }
                        is ProbeResult.Failed -> result.error
                    },
                    style = EssageTheme.typography.caption,
                    color = colors.contentMuted,
                )
            }
        }
    }
}

@Composable
private fun Command(text: String, onCopy: (String) -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = EssageTheme.shapes.s
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.content.copy(alpha = 0.06f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = EssageTheme.typography.mono.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = EssageTheme.typography.body.fontSize * 0.8f),
            softWrap = false,
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
                .padding(start = spacing.m, top = spacing.m, bottom = spacing.m),
        )
        GlyphButton(type = GlyphType.Copy, label = "Copy command", onClick = { onCopy(text) }, bordered = false, size = 40.dp)
    }
}

private data class SetupStep(val text: String, val command: String? = null)

private fun setupSteps(kind: AgentKind): List<SetupStep> = when (kind) {
    AgentKind.ClaudeCode -> listOf(
        SetupStep("Get the essage-channel bridge (in the Essage repository under tools/) and install it:", "cd tools/essage-channel && npm install"),
        SetupStep("Register it with Claude Code for all your projects (run it in that same folder):", "claude mcp add --scope user essage -- node \"\$PWD/essage-channel.mjs\""),
        SetupStep("Start Claude Code with the channel, inside tmux so it keeps running:", "claude --dangerously-load-development-channels server:essage"),
        SetupStep("Make it reachable on your tailnet:", "tailscale serve --bg --https=8790 http://127.0.0.1:8790"),
        SetupStep("Then the address is https://<computer>.<tailnet>.ts.net:8790. The token:", "node essage-channel.mjs --print-token"),
    )
    AgentKind.OpenClaw -> listOf(
        SetupStep("Turn on the gateway's chat endpoint in your OpenClaw config (gateway.http.endpoints.chatCompletions.enabled = true), then restart the gateway."),
        SetupStep("Make the gateway reachable on your tailnet:", "tailscale serve --bg --https=18789 http://127.0.0.1:18789"),
        SetupStep("Address: https://<computer>.<tailnet>.ts.net:18789. Token: your gateway token. Model openclaw/default talks to your main agent; openclaw/<id> picks another."),
    )
    AgentKind.OpenAi -> listOf(
        SetupStep("Any server with an OpenAI-style /v1/chat/completions works: Ollama, LM Studio, llama.cpp, vLLM, LiteLLM, or your own harness."),
        SetupStep("For Ollama, make it reachable on your tailnet:", "tailscale serve --bg --https=11434 http://127.0.0.1:11434"),
        SetupStep("Address: https://<computer>.<tailnet>.ts.net:11434, then Test connection to pick a model."),
    )
}

private fun kindBlurb(kind: AgentKind) = when (kind) {
    AgentKind.ClaudeCode -> "A Claude Code session on your computer, through the essage-channel bridge. Approve its tool use from here."
    AgentKind.OpenClaw -> "Your OpenClaw gateway. It keeps the conversation and memory on its side."
    AgentKind.OpenAi -> "Ollama, LM Studio, vLLM or any harness that speaks the OpenAI chat API."
}

private fun addressHint(kind: AgentKind) = when (kind) {
    AgentKind.ClaudeCode -> "laptop.tail1234.ts.net:8790"
    AgentKind.OpenClaw -> "laptop.tail1234.ts.net:18789"
    AgentKind.OpenAi -> "100.101.102.103:11434"
}

private fun tokenHint(kind: AgentKind) = when (kind) {
    AgentKind.ClaudeCode -> "From --print-token"
    AgentKind.OpenClaw -> "Gateway token"
    AgentKind.OpenAi -> "Only if the server asks for one"
}
