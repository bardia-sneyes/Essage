package com.essage.app.conversation

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.intelligence.ReactionParser

/**
 * Wraps a bubble and pins its reactions to the bottom corner that faces the middle of the
 * screen, overlapping the edge. The corner is a logical one, so it mirrors in right-to-left.
 * Without reactions it is just [content].
 */
@Composable
internal fun ReactionOverlay(
    reactions: List<ReactionParser.Chip>,
    outgoing: Boolean,
    content: @Composable () -> Unit,
) {
    // Only a reaction that comes in while the bubble is on screen springs in; scrolling back to
    // one that was already there shows it as it is.
    val arrives = remember { reactions.isEmpty() }
    if (reactions.isEmpty()) {
        content()
        return
    }
    Box(Modifier.padding(bottom = CHIP_DROP)) {
        content()
        ReactionChips(
            reactions = reactions,
            pop = arrives,
            modifier = Modifier
                .align(if (outgoing) Alignment.BottomStart else Alignment.BottomEnd)
                .offset(y = CHIP_DROP)
                .padding(horizontal = EssageTheme.spacing.m),
        )
    }
}

private val CHIP_DROP = 11.dp

/** The emoji chip (with a count above one), springing in when [pop] (a reaction that just came in). */
@Composable
internal fun ReactionChips(reactions: List<ReactionParser.Chip>, modifier: Modifier = Modifier, pop: Boolean = true) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val shape = RoundedCornerShape(50)
    val reduced = EssageTheme.reducedMotion
    val spring = EssageMotion.bouncy<Float>()
    val scale = remember { Animatable(if (reduced || !pop) 1f else 0.4f) }
    LaunchedEffect(Unit) {
        if (scale.value < 1f) scale.animateTo(1f, spring)
    }
    val description = stringResource(
        R.string.conv_reaction_desc,
        reactions.joinToString(", ") { if (it.count > 1) "${it.emoji} ${it.count}" else it.emoji },
    )
    Row(
        modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .background(colors.surface, shape)
            .border(1.dp, colors.glassBorder, shape)
            .padding(horizontal = EssageTheme.spacing.s, vertical = EssageTheme.spacing.xxs + 1.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        reactions.forEachIndexed { index, chip ->
            if (index > 0) Box(Modifier.padding(start = 6.dp))
            Text(text = chip.emoji, style = type.caption)
            if (chip.count > 1) {
                Text(
                    text = localDigits(chip.count),
                    style = type.caption,
                    color = colors.contentMuted,
                    modifier = Modifier.padding(start = 3.dp),
                )
            }
        }
    }
}
