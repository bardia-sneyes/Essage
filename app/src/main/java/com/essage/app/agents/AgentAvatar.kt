package com.essage.app.agents

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.core.agents.AgentKind
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.theme.EssageTheme

/** The glyph that marks an agent of [kind]: a prompt for coding agents (Claude Code, OpenCode), a spark for the others. */
fun agentGlyph(kind: AgentKind): GlyphType = if (kind.isCodingAgent) GlyphType.Terminal else GlyphType.Sparkle

/**
 * An agent's avatar: the same initials monogram as a contact, with a small inverted badge at
 * the bottom end carrying [agentGlyph], so an agent reads as an agent at a glance in the inbox.
 */
@Composable
fun AgentAvatar(
    name: String,
    kind: AgentKind,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    val badge = size * 0.4f
    val description = stringResource(R.string.agent_avatar_description, name)
    Box(modifier.size(size).semantics { contentDescription = description }) {
        Monogram(name = name, size = size, accent = accent)
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .size(badge)
                .border(2.dp, colors.background, CircleShape)
                .background(colors.content, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(agentGlyph(kind), size = badge * 0.58f, color = if (colors.isDark) Color.Black else Color.White)
        }
    }
}
