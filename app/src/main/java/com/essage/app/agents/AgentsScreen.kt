package com.essage.app.agents

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.NoticeCard
import com.essage.app.ui.Stagger
import com.essage.core.agents.Agent
import com.essage.core.agents.AgentKind
import com.essage.core.agents.TailnetGuard
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.theme.EssageTheme

/** Settings > Agents: your agents, adding one, and staying connected in the background. */
@Composable
fun AgentsScreen(
    onBack: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onAddAgent: () -> Unit,
) {
    val app = LocalContext.current.essageApp
    val agentsFlow = remember { app.agentStore.agents() }
    val agents by agentsFlow.collectAsStateWithLifecycle(initialValue = null)
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    AgentsContent(
        agents = agents,
        background = settings.agentsInBackground,
        onBackgroundChange = { on -> app.settings.update { it.copy(agentsInBackground = on) } },
        onBack = onBack,
        onOpenAgent = onOpenAgent,
        onAddAgent = onAddAgent,
    )
}

@Composable
fun AgentsContent(
    agents: List<Agent>?,
    background: Boolean,
    onBackgroundChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onOpenAgent: (Long) -> Unit,
    onAddAgent: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    LargeTitleScaffold(title = "Agents", onBack = onBack) { stagger ->
        item(key = "intro") {
            Section(stagger, "intro", 1) {
                NoticeCard(
                    text = "Chat with AI agents running on your own computers, right next to your texts. " +
                        "Essage reaches them over Tailscale only, and they can't read or send your messages.",
                    glyph = GlyphType.Terminal,
                )
            }
        }
        item(key = "list") {
            Section(stagger, "list", 2, "Your agents") {
                if (agents == null) {
                    SkeletonRows(count = 2)
                } else {
                    GroupCard {
                        agents.forEachIndexed { index, agent ->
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
                            title = "Add agent",
                            subtitle = if (agents.isEmpty()) "Claude Code, OpenClaw, Ollama or any OpenAI-style server" else null,
                            leading = { IconTile(GlyphType.Plus, hue = 0.6f) },
                            trailing = { Chevron() },
                            onClick = onAddAgent,
                            divider = agents.isNotEmpty(),
                        )
                    }
                }
            }
        }
        item(key = "background") {
            Section(stagger, "background", 3, "Background") {
                GroupCard {
                    CardRow(
                        title = "Stay connected",
                        subtitle = "Get Claude Code replies and approval requests while Essage is closed. " +
                            "Android shows a quiet ongoing notification while it's on.",
                        leading = { IconTile(GlyphType.Refresh, hue = 0.2f) },
                        trailing = { EssageSwitch(checked = background, onCheckedChange = onBackgroundChange) },
                    )
                }
                Muted(
                    "Other agents answer while their chat is open, so they don't need this.",
                    Modifier.padding(start = spacing.xs, end = spacing.xs, top = spacing.s),
                )
            }
        }
        item(key = "how") {
            Section(stagger, "how", 4, "How it connects") {
                GroupCard {
                    Column(Modifier.padding(spacing.cardPadding)) {
                        HowLine("1", "Install Tailscale on this phone and on the computer your agent runs on, signed in to the same account.")
                        HowLine("2", "Start the agent's server there. Each agent's settings show the exact command.")
                        HowLine("3", "Use the computer's MagicDNS name or its 100.x address. Anything off your tailnet is refused.")
                    }
                }
            }
        }
    }
}

internal fun agentSummary(agent: Agent): String {
    val host = TailnetGuard.hostOf(agent.baseUrl).orEmpty()
    val what = when (agent.kind) {
        AgentKind.OpenAi -> agent.model.ifBlank { agent.kind.label }
        else -> agent.kind.label
    }
    return listOf(what, host).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun HowLine(number: String, text: String) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier.padding(vertical = spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Text(number, style = EssageTheme.typography.bodyStrong, color = EssageTheme.colors.contentMuted)
        Text(text, style = EssageTheme.typography.body, modifier = Modifier.weight(1f))
    }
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
