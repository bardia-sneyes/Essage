package com.essage.app.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.Stagger
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.Computer
import com.essage.core.agents.TailnetGuard
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.theme.EssageTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings > Agents: your computers and their agents, adding more, and staying connected in the background. */
@Composable
fun AgentsScreen(
    onBack: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onAddAgent: () -> Unit,
    onSetUpComputer: (Long?) -> Unit,
) {
    val app = LocalContext.current.essageApp
    val agentsFlow = remember { app.agentStore.agents() }
    val computersFlow = remember { app.agentStore.computers() }
    val agents by agentsFlow.collectAsStateWithLifecycle(initialValue = null)
    val computers by computersFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var removing by remember { mutableStateOf<Computer?>(null) }
    AgentsContent(
        agents = agents,
        computers = computers,
        background = settings.agentsInBackground,
        onBackgroundChange = { on -> app.settings.update { it.copy(agentsInBackground = on) } },
        onBack = onBack,
        onOpenAgent = onOpenAgent,
        onAddAgent = onAddAgent,
        onSetUpComputer = onSetUpComputer,
        onRemoveComputer = { removing = it },
    )
    removing?.let { computer ->
        ConfirmDialog(
            title = stringResource(R.string.agents_computer_remove_title, computer.name),
            message = stringResource(R.string.agents_computer_remove_message),
            confirmLabel = stringResource(R.string.agent_remove),
            onConfirm = {
                removing = null
                scope.launch {
                    withContext(Dispatchers.IO) {
                        app.computerLinks.drop(computer.id)
                        app.agentStore.deleteComputer(computer.id)
                    }
                    app.agents.refresh()
                }
            },
            onDismiss = { removing = null },
        )
    }
}

@Composable
fun AgentsContent(
    agents: List<Agent>?,
    computers: List<Computer>,
    background: Boolean,
    onBackgroundChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onAddAgent: () -> Unit,
    onSetUpComputer: (Long?) -> Unit,
    onRemoveComputer: (Computer) -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    LargeTitleScaffold(title = stringResource(R.string.agent_agents_title), onBack = onBack) { stagger ->
        item(key = "intro") {
            Section(stagger, "intro", 1) {
                Muted(stringResource(R.string.agents_intro), Modifier.padding(start = spacing.xs, end = spacing.xs, bottom = spacing.s))
                GroupCard {
                    CardRow(
                        title = stringResource(R.string.agents_setup_row),
                        subtitle = stringResource(R.string.agents_setup_row_subtitle),
                        leading = { IconTile(GlyphType.Computer, hue = 0.7f, size = 40.dp) },
                        trailing = { Chevron() },
                        onClick = { onSetUpComputer(null) },
                    )
                }
            }
        }
        if (agents == null) {
            item(key = "loading") {
                Section(stagger, "loading", 2) { SkeletonRows(count = 2) }
            }
        } else {
            computers.forEachIndexed { index, computer ->
                val onIt = agents.filter { it.computerId == computer.id }
                item(key = "computer-${computer.id}") {
                    Section(stagger, "computer-${computer.id}", index + 2, computer.name, trailing = computer.host.takeIf { it != computer.name }) {
                        GroupCard {
                            onIt.forEachIndexed { row, agent ->
                                CardRow(
                                    title = agent.name,
                                    subtitle = computerAgentSummary(agent),
                                    leading = { AgentAvatar(name = agent.name, kind = agent.kind, size = 34.dp) },
                                    trailing = { Chevron() },
                                    onClick = { onOpenAgent(agent.id) },
                                    divider = row > 0,
                                )
                            }
                            CardRow(
                                title = stringResource(R.string.agents_computer_more),
                                leading = { IconTile(GlyphType.Refresh, hue = 0.3f) },
                                trailing = { Chevron() },
                                onClick = { onSetUpComputer(computer.id) },
                                divider = onIt.isNotEmpty(),
                            )
                            CardRow(
                                title = stringResource(R.string.agents_computer_remove),
                                leading = { IconTile(GlyphType.Trash, danger = true) },
                                titleColor = colors.danger,
                                onClick = { onRemoveComputer(computer) },
                                divider = true,
                            )
                        }
                    }
                }
            }
            val loose = agents.filter { agent -> agent.computerId == null || computers.none { it.id == agent.computerId } }
            item(key = "list") {
                Section(stagger, "list", computers.size + 2, stringResource(R.string.agents_other_section)) {
                    GroupCard {
                        loose.forEachIndexed { index, agent ->
                            CardRow(
                                title = agent.name,
                                subtitle = agentSummary(agent),
                                leading = { AgentAvatar(name = agent.name, kind = agent.kind, size = 34.dp) },
                                trailing = { Chevron() },
                                onClick = { onOpenAgent(agent.id) },
                                divider = index > 0,
                            )
                        }
                        CardRow(
                            title = stringResource(R.string.agents_add_by_address),
                            subtitle = if (loose.isEmpty()) stringResource(R.string.setup_by_address_subtitle) else null,
                            leading = { IconTile(GlyphType.Link, hue = 0.6f) },
                            trailing = { Chevron() },
                            onClick = onAddAgent,
                            divider = loose.isNotEmpty(),
                        )
                    }
                }
            }
        }
        item(key = "background") {
            Section(stagger, "background", computers.size + 3, stringResource(R.string.agent_background_section)) {
                GroupCard {
                    CardRow(
                        title = stringResource(R.string.agent_stay_connected),
                        subtitle = stringResource(R.string.agent_stay_connected_subtitle),
                        leading = { IconTile(GlyphType.Refresh, hue = 0.2f) },
                        trailing = { EssageSwitch(checked = background, onCheckedChange = onBackgroundChange) },
                    )
                }
                Muted(
                    stringResource(R.string.agent_background_note),
                    Modifier.padding(start = spacing.xs, end = spacing.xs, top = spacing.s),
                )
            }
        }
    }
}

@Composable
internal fun agentSummary(agent: Agent): String {
    val host = TailnetGuard.hostOf(agent.baseUrl).orEmpty()
    val what = when (agent.kind) {
        AgentKind.OpenAi -> agent.model.ifBlank { kindLabel(agent.kind) }
        else -> kindLabel(agent.kind)
    }
    return listOf(what, host).filter { it.isNotBlank() }.joinToString(" · ")
}

/** For an agent on a computer, whose address says nothing: what it is, and its kind when renamed. */
@Composable
internal fun computerAgentSummary(agent: Agent): String {
    val role = when {
        agent.kind.isCodingAgent -> stringResource(R.string.agents_role_coding)
        agent.kind == AgentKind.OpenAi -> agent.model.ifBlank { stringResource(R.string.agents_role_model) }
        else -> stringResource(R.string.agents_role_assistant)
    }
    val kind = kindLabel(agent.kind).takeIf { it != agent.name && agent.kind != AgentKind.OpenAi }
    return listOfNotNull(kind, role).joinToString(" · ")
}

/** [AgentKind.label] in the app language; only "OpenAI-compatible" is a phrase, the rest are names. */
@Composable
internal fun kindLabel(kind: AgentKind): String = when (kind) {
    AgentKind.OpenAi -> stringResource(R.string.agent_kind_openai)
    else -> kind.label
}

@Composable
internal fun Section(
    stagger: Stagger,
    key: String,
    index: Int,
    title: String? = null,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(with(stagger) { Modifier.enter(key, index) }.padding(horizontal = EssageTheme.spacing.gutter)) {
        if (title != null) CardLabel(title, trailing = trailing)
        content()
    }
}

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted, modifier = modifier)
}
