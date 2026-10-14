package com.essage.app.agents

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.ConfirmDialog
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.AgentMessage
import com.essage.core.agents.Decision
import com.essage.core.agents.LinkState
import com.essage.core.agents.MessageState
import com.essage.core.agents.PermissionRequest
import com.essage.core.agents.Role
import com.essage.core.agents.TailnetGuard
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.component.softShadow
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageShapes
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import kotlinx.coroutines.launch

@Composable
fun AgentChatScreen(
    agentId: Long,
    onBack: () -> Unit,
    onEditAgent: (Long) -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val viewModel: AgentChatViewModel = viewModel(key = "agent-$agentId") {
        AgentChatViewModel(agentId, app.agentStore, app.agents)
    }
    val agent by viewModel.agent.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val streaming by viewModel.streaming.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val link by viewModel.link.collectAsStateWithLifecycle()
    val computer by viewModel.computer.collectAsStateWithLifecycle()
    val haptics = rememberEssageHaptics()
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    var showMenu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf<AgentMessage?>(null) }
    val listState = rememberLazyListState()

    LifecycleResumeEffect(agentId) {
        ActiveAgentChat.agentId = agentId
        app.agentNotifier.cancelChat(agentId)
        viewModel.markRead()
        onPauseOrDispose {
            if (ActiveAgentChat.agentId == agentId) ActiveAgentChat.agentId = null
        }
    }
    // Anything that lands while the chat is open is read.
    LaunchedEffect(entries?.firstOrNull()?.key) { viewModel.markRead() }

    val copiedLabel = stringResource(R.string.agent_copied)
    val newSessionText = newSessionNotice(agent?.kind)

    val startError = viewModel.startError
    val startFailed = startError?.let { stringResource(R.string.agent_start_failed, it) }
    LaunchedEffect(startError) {
        if (startFailed != null) {
            snackbar.show(startFailed)
            viewModel.startErrorShown()
        }
    }

    fun copy(text: String, what: String) {
        copyPlain(context, text, what)
        haptics.confirm()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) scope.launch { snackbar.show(copiedLabel) }
    }

    AgentChatContent(
        state = AgentChatState(
            agent = agent,
            entries = entries,
            streaming = streaming,
            busy = busy,
            link = link,
            draft = viewModel.draft,
            computer = computer,
            starting = viewModel.starting,
        ),
        listState = listState,
        snackbar = snackbar,
        actions = AgentChatActions(
            onBack = onBack,
            onMenu = { showMenu = true },
            onDraftChange = viewModel::updateDraft,
            onSend = {
                haptics.confirm()
                viewModel.send()
            },
            onSuggestion = { text ->
                haptics.tick()
                viewModel.send(text)
            },
            onStop = {
                haptics.press()
                viewModel.stop()
            },
            onRetry = viewModel::retry,
            onLongPress = { message ->
                haptics.longPress()
                pressed = message
            },
            onDecide = { request, allow ->
                haptics.confirm()
                viewModel.decide(request.requestId, allow)
            },
            onCopyCode = { copy(it, "code") },
            onEdit = { onEditAgent(agentId) },
            onStart = {
                haptics.press()
                viewModel.start()
            },
        ),
    )

    if (viewModel.confirmingStart) {
        val where = computer ?: stringResource(R.string.agent_your_computer)
        ConfirmDialog(
            title = stringResource(R.string.setup_confirm_title),
            message = listOf(
                stringResource(R.string.setup_confirm_detail),
                stringResource(R.string.setup_confirm_quote),
                stringResource(R.string.setup_confirm_note, where),
            ).joinToString("\n\n"),
            confirmLabel = stringResource(R.string.setup_confirm),
            onConfirm = { viewModel.start(confirm = true) },
            onDismiss = viewModel::cancelStart,
        )
    }

    if (showMenu) {
        val current = agent
        EssageDialog(title = current?.name ?: stringResource(R.string.agent_fallback_name), onDismiss = { showMenu = false }) {
            EssageButton(text = stringResource(R.string.agent_settings), style = EssageButtonStyle.Outline, onClick = {
                showMenu = false
                onEditAgent(agentId)
            })
            EssageButton(text = stringResource(if (current?.muted == true) R.string.agent_unmute else R.string.agent_mute), style = EssageButtonStyle.Outline, onClick = {
                showMenu = false
                viewModel.setMuted(current?.muted != true)
            })
            EssageButton(text = stringResource(R.string.agent_clear_chat), style = EssageButtonStyle.Outline, onClick = {
                showMenu = false
                confirmClear = true
            })
            EssageButton(text = stringResource(R.string.agent_new_session), onClick = {
                showMenu = false
                viewModel.newSession()
                scope.launch { snackbar.show(newSessionText) }
            })
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.agent_clear_title),
            message = stringResource(R.string.agent_clear_message, agent?.name ?: stringResource(R.string.agent_the_agent)),
            confirmLabel = stringResource(R.string.agent_clear),
            onConfirm = {
                confirmClear = false
                viewModel.clear()
            },
            onDismiss = { confirmClear = false },
        )
    }

    pressed?.let { message ->
        val text = if (message.role == Role.Permission) permissionText(message.permission) else message.text
        EssageDialog(title = stringResource(R.string.agent_message_title), onDismiss = { pressed = null }) {
            EssageButton(text = stringResource(R.string.agent_delete), style = EssageButtonStyle.Outline, onClick = {
                pressed = null
                viewModel.delete(message)
            })
            if (message.state == MessageState.Failed && message.role != Role.Notice) {
                EssageButton(text = stringResource(R.string.agent_try_again), style = EssageButtonStyle.Outline, onClick = {
                    pressed = null
                    viewModel.retry(message)
                })
            }
            if (text.isNotBlank()) {
                EssageButton(text = stringResource(R.string.agent_copy), onClick = {
                    pressed = null
                    copy(text, "message")
                })
            }
        }
    }
}

@Composable
private fun newSessionNotice(kind: AgentKind?) = when (kind) {
    AgentKind.ClaudeCode -> stringResource(R.string.agent_new_session_notice_claude)
    else -> stringResource(R.string.agent_new_session_notice)
}

private fun permissionText(request: PermissionRequest?): String =
    listOfNotNull(request?.toolName, request?.description, request?.inputPreview).filter { it.isNotBlank() }.joinToString("\n")

/** Everything the chat shows, for [AgentChatContent] (and the screenshot tests). */
data class AgentChatState(
    val agent: Agent?,
    val entries: List<AgentEntry>?,
    val streaming: Map<Long, String> = emptyMap(),
    val busy: Boolean = false,
    val link: LinkState? = null,
    val draft: String = "",
    /** The computer the agent runs on, by name, when Essage set it up there. */
    val computer: String? = null,
    val starting: Boolean = false,
)

class AgentChatActions(
    val onBack: () -> Unit = {},
    val onMenu: () -> Unit = {},
    val onDraftChange: (String) -> Unit = {},
    val onSend: () -> Unit = {},
    val onSuggestion: (String) -> Unit = {},
    val onStop: () -> Unit = {},
    val onRetry: (AgentMessage) -> Unit = {},
    val onLongPress: (AgentMessage) -> Unit = {},
    val onDecide: (PermissionRequest, Boolean) -> Unit = { _, _ -> },
    val onCopyCode: (String) -> Unit = {},
    val onEdit: () -> Unit = {},
    val onStart: () -> Unit = {},
)

@Composable
fun AgentChatContent(
    state: AgentChatState,
    listState: LazyListState = rememberLazyListState(),
    snackbar: EssageSnackbarHostState = remember { EssageSnackbarHostState() },
    actions: AgentChatActions = AgentChatActions(),
) {
    val agent = state.agent
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val density = LocalDensity.current
    val reduced = EssageTheme.reducedMotion
    val backdrop = rememberBackdrop()
    var topHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }
    val entries = state.entries
    // Keys on screen when the chat opened; anything newer springs in.
    val initialKeys = remember(entries == null) { entries?.mapTo(HashSet()) { it.key } }
    val requestResponse = agent?.kind?.isRequestResponse ?: true

    // Stay with the newest message unless the user scrolled back.
    val newestKey = entries?.firstOrNull()?.key
    val newestText = (entries?.firstOrNull() as? AgentEntry.Bubble)?.let { state.streaming[it.message.id]?.length }
    // Rows arriving above a kept key, or the composer changing height, would otherwise leave the
    // newest row under the composer.
    LaunchedEffect(newestKey, newestText, entries?.size, bottomHeight) {
        if (newestKey != null && listState.firstVisibleItemIndex <= 2) listState.scrollToItem(0)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .backdropSource(backdrop),
        ) {
            AuroraBackground(
                Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                intensity = 0.55f,
            )
            val topPad = with(density) { topHeight.toDp() }
            val bottomPad = with(density) { bottomHeight.toDp() }
            if (entries == null) {
                LoadingBar(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(top = topPad, start = spacing.gutter, end = spacing.gutter),
                )
            }
            if (entries != null && entries.none { it is AgentEntry.Bubble && it.message.role != Role.SessionStart } && agent != null) {
                AgentWelcome(
                    agent = agent,
                    computer = state.computer,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = topPad, bottom = bottomPad),
                )
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = spacing.gutter,
                    end = spacing.gutter,
                    top = topPad + spacing.s,
                    bottom = bottomPad + spacing.s,
                ),
            ) {
                items(
                    items = entries.orEmpty(),
                    key = { it.key },
                    contentType = { entry ->
                        when (entry) {
                            is AgentEntry.Day -> "day"
                            AgentEntry.Typing -> "typing"
                            is AgentEntry.Bubble -> entry.message.role.name
                        }
                    },
                ) { entry ->
                    val isNew = initialKeys != null && entry.key !in initialKeys
                    val appear = rememberEntrance(entry.key, 0, play = isNew)
                    Box(
                        Modifier
                            .animateItem(
                                fadeInSpec = null,
                                placementSpec = if (reduced) null else EssageMotion.standard(),
                                fadeOutSpec = if (reduced) null else EssageMotion.snappy(),
                            )
                            .entrance({ appear.value }, distance = 14.dp, scaleFrom = 0.96f),
                    ) {
                        when (entry) {
                            is AgentEntry.Day -> CenterPill(TimeFormat.dayLabel(entry.millis, System.currentTimeMillis()))
                            AgentEntry.Typing -> TypingBubble()
                            is AgentEntry.Bubble -> AgentRow(
                                entry = entry,
                                agent = agent,
                                live = state.streaming[entry.message.id],
                                actions = actions,
                            )
                        }
                    }
                }
            }
        }

        // Header: glass bar with the agent, its link, and its menu.
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { topHeight = it.height },
        ) {
            val lineColor = colors.lineSubtle
            GlassSurface(
                shape = RectangleShape,
                backdrop = backdrop,
                border = false,
                modifier = Modifier.drawBehind {
                    drawLine(lineColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                },
            ) {
                BackTopBar(
                    title = agent?.name ?: stringResource(R.string.agent_fallback_name),
                    subtitle = agent?.let { headerSubtitle(it, state.busy, state.link, state.computer) },
                    onBack = actions.onBack,
                    background = Color.Transparent,
                    leading = {
                        if (agent != null) {
                            Box {
                                AgentAvatar(name = agent.name, kind = agent.kind, size = 40.dp)
                                LinkDot(
                                    state = linkTone(agent, state.link),
                                    modifier = Modifier.align(Alignment.TopEnd),
                                )
                            }
                        }
                    },
                    actions = {
                        GlyphButton(type = GlyphType.More, label = stringResource(R.string.agent_options), onClick = actions.onMenu)
                    },
                )
            }
            val offline = state.link as? LinkState.Offline
            AnimatedVisibility(
                visible = offline != null && agent?.kind == AgentKind.ClaudeCode,
                enter = expandVertically(EssageMotion.standard<androidx.compose.ui.unit.IntSize>().orSnap(reduced)) + fadeIn(),
                exit = shrinkVertically(EssageMotion.standard<androidx.compose.ui.unit.IntSize>().orSnap(reduced)) + fadeOut(),
            ) {
                OfflineBanner(error = offline?.error.orEmpty(), onEdit = actions.onEdit)
            }
            val stopped = state.link as? LinkState.Stopped
            AnimatedVisibility(
                visible = stopped != null && agent != null,
                enter = expandVertically(EssageMotion.standard<androidx.compose.ui.unit.IntSize>().orSnap(reduced)) + fadeIn(),
                exit = shrinkVertically(EssageMotion.standard<androidx.compose.ui.unit.IntSize>().orSnap(reduced)) + fadeOut(),
            ) {
                StoppedBanner(
                    name = agent?.name.orEmpty(),
                    computer = stopped?.computer ?: state.computer.orEmpty(),
                    starting = state.starting,
                    onStart = actions.onStart,
                )
            }
        }

        // Composer, with starter suggestions on an empty chat.
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomHeight = it.height },
        ) {
            EssageSnackbarHost(snackbar, Modifier.padding(horizontal = spacing.gutter, vertical = spacing.s))
            val empty = entries != null && entries.none { it is AgentEntry.Bubble && it.message.role == Role.User }
            AgentComposer(
                draft = state.draft,
                onDraftChange = actions.onDraftChange,
                placeholder = agent?.let { stringResource(R.string.agent_composer_placeholder, it.name) } ?: stringResource(R.string.agent_message_title),
                suggestions = if (empty && state.draft.isEmpty() && agent != null) starters(agent.kind) else emptyList(),
                onSuggestion = actions.onSuggestion,
                // A stateless agent's reply can be stopped; Claude Code takes new messages while it works.
                stoppable = state.busy && requestResponse,
                onSend = actions.onSend,
                onStop = actions.onStop,
                backdrop = backdrop,
                enabled = agent != null,
            )
        }
    }
}

@Composable
private fun starters(kind: AgentKind): List<String> = when (kind) {
    AgentKind.OpenCode -> listOf(
        stringResource(R.string.agent_starter_opencode_explain),
        stringResource(R.string.agent_starter_claude_run_tests),
        stringResource(R.string.agent_starter_claude_summarize),
    )
    AgentKind.ClaudeCode -> listOf(
        stringResource(R.string.agent_starter_claude_working_on),
        stringResource(R.string.agent_starter_claude_run_tests),
        stringResource(R.string.agent_starter_claude_summarize),
    )
    else -> listOf(
        stringResource(R.string.agent_starter_what_can_you_do),
        stringResource(R.string.agent_starter_plan_day),
        stringResource(R.string.agent_starter_explain),
    )
}

/** Online / connecting / offline as a small dot on the avatar; quiet for stateless agents. */
private enum class LinkTone { None, Online, Waiting, Offline }

private fun linkTone(agent: Agent, link: LinkState?): LinkTone = when {
    agent.kind.isRequestResponse -> LinkTone.None
    link is LinkState.Online -> LinkTone.Online
    link is LinkState.Offline || link is LinkState.Stopped -> LinkTone.Offline
    else -> LinkTone.Waiting
}

@Composable
internal fun headerSubtitle(agent: Agent, busy: Boolean, link: LinkState?, computer: String? = null): String {
    val host = computer ?: TailnetGuard.hostOf(agent.baseUrl).orEmpty()
    return when {
        busy -> stringResource(if (agent.kind.isCodingAgent) R.string.agent_working else R.string.agent_writing)
        agent.kind == AgentKind.ClaudeCode -> when (link) {
            LinkState.Online -> stringResource(R.string.agent_header_online, host)
            is LinkState.Stopped -> stringResource(R.string.agent_header_stopped, link.computer)
            is LinkState.Offline -> stringResource(R.string.agent_header_offline_retrying)
            else -> stringResource(R.string.agent_header_connecting, host)
        }
        else -> listOf(agent.model.ifBlank { kindLabel(agent.kind) }, host).filter { it.isNotBlank() }.joinToString(" · ")
    }
}

@Composable
private fun LinkDot(state: LinkTone, modifier: Modifier = Modifier) {
    if (state == LinkTone.None) return
    val colors = EssageTheme.colors
    val alpha = if (state == LinkTone.Waiting && !EssageTheme.reducedMotion) {
        val pulse = rememberInfiniteTransition(label = "linkDot")
        pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "linkDotAlpha").value
    } else {
        1f
    }
    val description = stringResource(
        when (state) {
            LinkTone.Online -> R.string.agent_link_connected
            LinkTone.Offline -> R.string.agent_link_offline
            else -> R.string.agent_link_connecting
        },
    )
    val fill = when (state) {
        LinkTone.Online -> colors.content
        LinkTone.Offline -> colors.danger
        else -> colors.contentMuted
    }
    Box(
        modifier
            .size(12.dp)
            .border(2.dp, colors.background, CircleShape)
            .padding(2.dp)
            .alpha(alpha)
            .background(fill, CircleShape)
            .semantics {
                contentDescription = description
            },
    )
}

@Composable
private fun OfflineBanner(error: String, onEdit: () -> Unit) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.m
    Row(
        Modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.danger.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
            .border(1.dp, colors.danger.copy(alpha = 0.35f), shape)
            .clickable(onClickLabel = stringResource(R.string.agent_settings_label), onClick = onEdit)
            .padding(horizontal = spacing.cardPadding, vertical = spacing.m)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(GlyphType.Refresh, size = 18.dp, color = colors.danger)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.agent_offline_title), style = EssageTheme.typography.bodyStrong, color = colors.content)
            Text(
                text = error.ifBlank { stringResource(R.string.agent_offline_retrying) },
                style = EssageTheme.typography.caption,
                color = colors.contentMuted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StoppedBanner(name: String, computer: String, starting: Boolean, onStart: () -> Unit) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.m
    Row(
        Modifier
            .padding(horizontal = spacing.gutter, vertical = spacing.s)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.line, shape)
            .padding(horizontal = spacing.cardPadding, vertical = spacing.m)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(GlyphType.Computer, size = 18.dp, color = colors.content)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.agent_stopped_title, name, computer), style = EssageTheme.typography.bodyStrong, color = colors.content)
            Text(
                text = stringResource(R.string.agent_stopped_detail),
                style = EssageTheme.typography.caption,
                color = colors.contentMuted,
            )
        }
        EssageButton(
            text = stringResource(if (starting) R.string.agent_starting else R.string.agent_start),
            onClick = onStart,
            enabled = !starting,
        )
    }
}

/** Shown on an empty chat: who this is and where the words go. */
@Composable
private fun AgentWelcome(agent: Agent, computer: String?, modifier: Modifier = Modifier) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val host = computer ?: TailnetGuard.hostOf(agent.baseUrl).orEmpty()
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        AgentAvatar(name = agent.name, kind = agent.kind, size = 72.dp)
        Text(agent.name, style = EssageTheme.typography.title, textAlign = TextAlign.Center)
        Text(
            text = when (agent.kind) {
                AgentKind.ClaudeCode -> stringResource(R.string.agent_welcome_claude, host)
                AgentKind.OpenClaw -> stringResource(R.string.agent_welcome_openclaw, host)
                AgentKind.OpenAi -> stringResource(R.string.agent_welcome_openai, agent.model.ifBlank { stringResource(R.string.agent_your_model) }, host)
                AgentKind.Hermes -> stringResource(R.string.agent_welcome_hermes, host)
                AgentKind.OpenCode -> stringResource(R.string.agent_welcome_opencode, host)
            },
            style = EssageTheme.typography.body,
            color = colors.contentMuted,
            textAlign = TextAlign.Center,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(GlyphType.Key, size = 13.dp, color = colors.contentMuted)
            Text(
                text = stringResource(R.string.agent_welcome_privacy),
                style = EssageTheme.typography.caption,
                color = colors.contentMuted,
            )
        }
    }
}

@Composable
private fun CenterPill(text: String) {
    val spacing = EssageTheme.spacing
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.m),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = EssageTheme.typography.caption.copy(
                fontFamily = EssageTheme.typography.fonts.semiBold,
                fontWeight = FontWeight.SemiBold,
            ),
            color = EssageTheme.colors.contentMuted,
            modifier = Modifier
                .glass(EssageTheme.shapes.pill, EssageTheme.colors)
                .padding(horizontal = spacing.m, vertical = spacing.xs + spacing.xxs),
        )
    }
}

@Composable
private fun AgentRow(entry: AgentEntry.Bubble, agent: Agent?, live: String?, actions: AgentChatActions) {
    val message = entry.message
    when (message.role) {
        Role.User -> UserBubble(entry, actions)
        Role.Assistant -> AssistantBubble(entry, agent, live, actions)
        Role.Permission -> message.permission?.let { PermissionCard(message, it, agent, actions) }
        Role.SessionStart -> SessionDivider()
        Role.Notice -> NoticeLine(message, actions)
    }
}

private fun userShape(startsRun: Boolean, endsRun: Boolean): RoundedCornerShape {
    val round = EssageShapes.BubbleRadius
    val join = EssageShapes.BubbleJoin
    return RoundedCornerShape(
        topStart = round,
        topEnd = if (startsRun) round else join,
        bottomEnd = if (endsRun) 8.dp else join,
        bottomStart = round,
    )
}

private fun agentShape(startsRun: Boolean, endsRun: Boolean): RoundedCornerShape {
    val round = EssageShapes.BubbleRadius
    val join = EssageShapes.BubbleJoin
    return RoundedCornerShape(
        topStart = if (startsRun) round else join,
        topEnd = round,
        bottomEnd = round,
        bottomStart = if (endsRun) 8.dp else join,
    )
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun UserBubble(entry: AgentEntry.Bubble, actions: AgentChatActions) {
    val message = entry.message
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val failed = message.state == MessageState.Failed
    val shape = userShape(entry.startsRun, entry.endsRun)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (entry.startsRun) spacing.s else 1.5.dp, bottom = if (entry.endsRun) spacing.xs else 1.5.dp),
        horizontalAlignment = Alignment.End,
    ) {
        val face = if (failed) {
            Modifier
                .background(colors.danger.copy(alpha = if (colors.isDark) 0.16f else 0.10f), shape)
                .border(1.dp, colors.danger.copy(alpha = 0.55f), shape)
        } else {
            Modifier
                .glow(shape, 16.dp, brush = colors.brand, offsetY = 6.dp, alpha = if (entry.endsRun) 0.14f else 0.08f)
                .background(Brush.linearGradient(0f to colors.brandStart, 0.7f to colors.brandMid, 1f to lerp(colors.brandMid, colors.brandEnd, 0.45f)), shape)
        }
        Box(
            Modifier
                .widthIn(max = 320.dp)
                .fillMaxWidth(0.82f),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .then(face)
                    .clip(shape)
                    .combinedClickable(
                        onClick = { if (failed) actions.onRetry(message) },
                        onLongClick = { actions.onLongPress(message) },
                        onClickLabel = if (failed) stringResource(R.string.agent_try_again) else null,
                    )
                    .padding(horizontal = spacing.bubbleH, vertical = spacing.bubbleV),
            ) {
                Text(message.text, style = type.body, color = if (failed) colors.content else colors.onAccent)
            }
        }
        if (entry.endsRun || failed || message.state == MessageState.Pending) {
            val status = when (message.state) {
                MessageState.Pending -> stringResource(R.string.agent_sending)
                MessageState.Failed -> message.error?.let { stringResource(R.string.agent_not_sent_reason, it) } ?: stringResource(R.string.agent_not_sent_tap_retry)
                else -> null
            }
            FlowRow(
                Modifier.padding(top = spacing.xs + spacing.xxs, start = spacing.s, end = spacing.s),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs + spacing.xxs, Alignment.End),
            ) {
                if (status != null) {
                    Text(status, style = type.caption, color = if (failed) colors.danger else colors.contentMuted)
                } else {
                    Text(TimeFormat.clock(message.createdAt), style = type.caption, color = colors.contentMuted)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun AssistantBubble(entry: AgentEntry.Bubble, agent: Agent?, live: String?, actions: AgentChatActions) {
    val message = entry.message
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val text = live ?: message.text
    val writing = message.state == MessageState.Pending
    val failed = message.state == MessageState.Failed
    val shape = agentShape(entry.startsRun, entry.endsRun)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (entry.startsRun) spacing.s else 1.5.dp, bottom = if (entry.endsRun) spacing.xs else 1.5.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        if (writing && text.isEmpty()) {
            TypingBubble(padded = false)
        } else if (text.isNotEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth(0.9f)
                    .softShadow(shape, EssageTheme.elevation.low, colors.shadow, enabled = !colors.isDark)
                    .background(colors.incoming, shape)
                    .border(1.dp, colors.glassBorder, shape)
                    .clip(shape)
                    .combinedClickable(
                        onClick = { if (failed) actions.onRetry(message) },
                        onLongClick = { actions.onLongPress(message) },
                    )
                    .padding(horizontal = spacing.bubbleH + 2.dp, vertical = spacing.bubbleV + 2.dp),
            ) {
                AgentMarkdown(
                    text = text,
                    ink = colors.content,
                    streaming = writing,
                    onCopy = actions.onCopyCode,
                )
            }
        }
        if (failed) {
            FlowRow(
                Modifier.padding(top = spacing.s),
                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Tag(text = stringResource(R.string.agent_try_again), glyph = GlyphType.Refresh, onClick = { actions.onRetry(message) })
                Text(
                    text = message.error ?: stringResource(R.string.agent_didnt_answer, agent?.name ?: stringResource(R.string.agent_the_agent)),
                    style = type.caption,
                    color = colors.danger,
                    modifier = Modifier
                        .padding(horizontal = spacing.xs)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        } else if (entry.endsRun && !writing) {
            val meta = listOfNotNull(
                TimeFormat.clock(message.createdAt),
                if (message.state == MessageState.Stopped) stringResource(R.string.agent_stopped) else null,
            ).joinToString(" · ")
            Text(
                text = meta,
                style = type.caption,
                color = colors.contentMuted,
                modifier = Modifier.padding(top = spacing.xs + spacing.xxs, start = spacing.s, end = spacing.s),
            )
        }
    }
}

/** Three dots breathing in an agent bubble: it is thinking or running tools. */
@Composable
private fun TypingBubble(padded: Boolean = true) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = agentShape(startsRun = true, endsRun = true)
    val reduced = EssageTheme.reducedMotion
    val transition = rememberInfiniteTransition(label = "typing")
    val typingDescription = stringResource(R.string.agent_typing_description)
    Row(
        Modifier
            .padding(vertical = if (padded) spacing.s else 0.dp)
            .softShadow(shape, EssageTheme.elevation.low, colors.shadow, enabled = !colors.isDark)
            .background(colors.incoming, shape)
            .border(1.dp, colors.glassBorder, shape)
            .padding(horizontal = spacing.bubbleH + 4.dp, vertical = spacing.bubbleV + 6.dp)
            .semantics { contentDescription = typingDescription },
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(3) { i ->
            val lift = if (reduced) {
                0.6f
            } else {
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        tween(durationMillis = 560, delayMillis = i * 140),
                        RepeatMode.Reverse,
                    ),
                    label = "dot$i",
                ).value
            }
            Box(
                Modifier
                    .size(7.dp)
                    .graphicsLayer {
                        translationY = -3.dp.toPx() * lift
                        alpha = 0.35f + 0.65f * lift
                    }
                    .background(colors.content, CircleShape),
            )
        }
    }
}

/** Claude Code asks to run a tool: what and with what, then Deny / Allow (or the answer given). */
@Composable
private fun PermissionCard(message: AgentMessage, request: PermissionRequest, agent: Agent?, actions: AgentChatActions) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val shape = EssageTheme.shapes.l
    val decided = request.decision
    val settle by animateFloatAsState(
        targetValue = if (decided == null) 1f else 0f,
        animationSpec = EssageMotion.standard<Float>().orSnap(EssageTheme.reducedMotion),
        label = "permissionSettle",
    )
    Column(
        Modifier
            .padding(vertical = spacing.s)
            .fillMaxWidth()
            .softShadow(shape, EssageTheme.elevation.low, colors.shadow, enabled = !colors.isDark && decided == null)
            .clip(shape)
            .background(if (decided == null) colors.surfaceRaised else colors.surface)
            .border(1.dp, lerp(colors.glassBorder, colors.content.copy(alpha = 0.4f), settle), shape)
            .combinedClickableLong { actions.onLongPress(message) }
            .padding(spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(colors.content.copy(alpha = 0.08f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(GlyphType.Key, size = 18.dp, color = colors.content)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.agent_wants_to_use, agent?.name ?: "Claude Code", request.toolName.ifBlank { stringResource(R.string.agent_a_tool) }),
                    style = type.bodyStrong,
                    color = colors.content,
                )
                if (request.description.isNotBlank()) {
                    Text(request.description, style = type.caption, color = colors.contentMuted)
                }
            }
        }
        if (request.inputPreview.isNotBlank()) {
            Text(
                text = request.inputPreview,
                style = type.mono.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = type.body.fontSize * 0.8f, lineHeight = type.body.lineHeight * 0.92f),
                color = colors.content,
                maxLines = 8,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(EssageTheme.shapes.s)
                    .background(colors.content.copy(alpha = 0.06f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = spacing.m, vertical = spacing.s + spacing.xxs),
            )
        }
        if (decided == null) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                EssageButton(
                    text = stringResource(R.string.agent_deny),
                    style = EssageButtonStyle.Outline,
                    onClick = { actions.onDecide(request, false) },
                    modifier = Modifier.weight(1f),
                    pressHaptic = false,
                )
                EssageButton(
                    text = stringResource(R.string.agent_allow),
                    onClick = { actions.onDecide(request, true) },
                    modifier = Modifier.weight(1f),
                    pressHaptic = false,
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Glyph(if (decided == Decision.Allow) GlyphType.Check else GlyphType.Close, size = 14.dp, color = colors.contentMuted)
                Text(
                    text = stringResource(if (decided == Decision.Allow) R.string.agent_allowed else R.string.agent_denied),
                    style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                    color = colors.contentMuted,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableLong(onLongClick: () -> Unit): Modifier =
    this.combinedClickable(onClick = {}, onLongClick = onLongClick, indication = null, interactionSource = null)

@Composable
private fun SessionDivider() {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(colors.lineSubtle))
        Text(
            text = stringResource(R.string.agent_new_session),
            style = EssageTheme.typography.caption.copy(fontFamily = EssageTheme.typography.fonts.semiBold, fontWeight = FontWeight.SemiBold),
            color = colors.contentMuted,
        )
        Box(Modifier.weight(1f).height(1.dp).background(colors.lineSubtle))
    }
}

@Composable
private fun NoticeLine(message: AgentMessage, actions: AgentChatActions) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Text(
        text = message.text,
        style = EssageTheme.typography.caption,
        color = if (message.state == MessageState.Failed) colors.danger else colors.contentMuted,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickableLong { actions.onLongPress(message) }
            .padding(horizontal = spacing.xl, vertical = spacing.s),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AgentComposer(
    draft: String,
    onDraftChange: (String) -> Unit,
    placeholder: String,
    suggestions: List<String>,
    onSuggestion: (String) -> Unit,
    stoppable: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
    backdrop: Backdrop,
    enabled: Boolean,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val fade = colors.background
    Column(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to fade.copy(alpha = 0f),
                        0.22f to fade.copy(alpha = 0.86f),
                        1f to fade.copy(alpha = 0.98f),
                    ),
                )
            }
            .navigationBarsPadding()
            .imePadding(),
    ) {
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.m),
                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
            ) {
                suggestions.forEachIndexed { index, text -> StarterChip(text, index) { onSuggestion(text) } }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.s + spacing.xxs, bottom = spacing.m),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            GlassSurface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                backdrop = backdrop,
            ) {
                EssageTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = placeholder,
                    singleLine = false,
                    framed = false,
                    shape = RoundedCornerShape(24.dp),
                    contentPadding = PaddingValues(horizontal = spacing.l, vertical = 11.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 180.dp),
                )
            }
            ActionDisc(
                stop = stoppable && draft.isBlank(),
                ready = enabled && draft.isNotBlank(),
                onSend = onSend,
                onStop = onStop,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
}

@Composable
private fun StarterChip(text: String, index: Int, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val appear = rememberEntrance(text, index, play = true)
    Row(
        Modifier
            .entrance({ appear.value }, distance = 10.dp, scaleFrom = 0.9f)
            .glass(EssageTheme.shapes.pill, colors)
            .clip(EssageTheme.shapes.pill)
            .clickable(role = SemanticsRole.Button, onClickLabel = stringResource(R.string.agent_send), onClick = onClick)
            .padding(horizontal = EssageTheme.spacing.chipH, vertical = EssageTheme.spacing.s + EssageTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (index == 0) Glyph(GlyphType.Sparkle, size = 13.dp, color = colors.accentText)
        Text(text = text, style = EssageTheme.typography.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Send, or Stop while a reply is being written: a glass disc that lights up in the brand
 * gradient when there is something to send, and turns into a square while it can stop.
 */
@Composable
private fun ActionDisc(stop: Boolean, ready: Boolean, onSend: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val lit by animateFloatAsState(
        targetValue = if (ready || stop) 1f else 0f,
        animationSpec = EssageMotion.bouncy<Float>().orSnap(reduced),
        label = "discLit",
    )
    val label = stringResource(if (stop) R.string.agent_stop else R.string.agent_send)
    val brand = colors.brand
    val m = lit.coerceIn(0f, 1f)
    Box(
        modifier
            .size(44.dp)
            .graphicsLayer {
                val s = 0.92f + 0.08f * lit
                scaleX = s
                scaleY = s
            }
            .glow(CircleShape, 16.dp, brush = brand, offsetY = 5.dp, alpha = 0.3f * m)
            .glass(CircleShape, colors)
            .drawBehind { drawCircle(brand, alpha = m) }
            .clip(CircleShape)
            .clickable(
                enabled = ready || stop,
                role = SemanticsRole.Button,
                onClickLabel = label,
                onClick = if (stop) onStop else onSend,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(
            type = if (stop) GlyphType.Stop else GlyphType.Send,
            size = if (stop) 16.dp else 22.dp,
            color = lerp(colors.contentMuted, colors.onAccent, m),
            modifier = Modifier.graphicsLayer { rotationZ = if (stop) 0f else (1f - lit) * 90f },
        )
    }
}
