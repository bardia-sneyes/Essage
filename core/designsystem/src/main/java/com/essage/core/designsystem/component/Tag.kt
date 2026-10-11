package com.essage.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * Mono uppercase label in a box. Used for inbox sections (selectable) and for
 * extracted facts on a message, such as a code, an amount or a tracking number ([accent]).
 */
@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    accent: Boolean = false,
    /** A quiet warning: danger ink and frame, no fill (e.g. likely spam). */
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = EssageTheme.colors
    val haptics = rememberEssageHaptics()
    val fill by animateColorAsState(
        targetValue = when {
            selected -> colors.content
            accent -> colors.accent
            else -> Color.Transparent
        },
        animationSpec = EssageMotion.snappy(),
        label = "tagFill",
    )
    val ink by animateColorAsState(
        targetValue = when {
            selected -> colors.background
            accent -> colors.onAccent
            danger -> colors.danger
            else -> colors.content
        },
        animationSpec = EssageMotion.snappy(),
        label = "tagInk",
    )
    val clickable = if (onClick != null) {
        Modifier.clickable(role = Role.Tab) {
            haptics.tick()
            onClick()
        }
    } else {
        Modifier
    }
    Text(
        text = text.uppercase(),
        style = EssageTheme.typography.label,
        color = ink,
        modifier = modifier
            .then(clickable)
            .background(fill)
            .border(EssageTheme.stroke.regular, if (danger && !selected) colors.danger else colors.line)
            .padding(horizontal = EssageTheme.spacing.m, vertical = EssageTheme.spacing.s),
    )
}

/** A solid count slab, e.g. unread messages. Caps at 99+. */
@Composable
fun Counter(
    count: Int,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    Text(
        text = if (count > 99) "99+" else count.toString(),
        style = EssageTheme.typography.label,
        color = if (accent) colors.onAccent else colors.background,
        modifier = modifier
            .background(if (accent) colors.accent else colors.content)
            .padding(horizontal = EssageTheme.spacing.s, vertical = EssageTheme.spacing.xxs),
    )
}
