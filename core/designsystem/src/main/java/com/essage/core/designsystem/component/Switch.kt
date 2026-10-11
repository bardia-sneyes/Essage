package com.essage.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

private val TrackWidth = 56.dp
private val TrackHeight = 32.dp
private val ThumbSize = 20.dp
private val ThumbInset = 4.dp

/** Square switch. The thumb travels on a slightly bouncy spring. */
@Composable
fun EssageSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = EssageTheme.colors
    val stroke = EssageTheme.stroke
    val haptics = rememberEssageHaptics()
    val travel = TrackWidth - stroke.regular * 2 - ThumbInset * 2 - ThumbSize
    val thumbX by animateDpAsState(
        targetValue = if (checked) travel else 0.dp,
        animationSpec = EssageMotion.expressive(),
        label = "thumb",
    )
    val track by animateColorAsState(
        targetValue = if (checked) colors.accent else colors.background,
        animationSpec = EssageMotion.snappy(),
        label = "track",
    )
    val thumb by animateColorAsState(
        targetValue = if (checked) colors.onAccent else colors.content,
        animationSpec = EssageMotion.snappy(),
        label = "thumbColor",
    )

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = {
                    haptics.tick()
                    onCheckedChange(it)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(TrackWidth, TrackHeight)
                .background(track)
                .border(stroke.regular, colors.line)
                .padding(stroke.regular + ThumbInset),
        ) {
            Box(
                Modifier
                    .offset { IntOffset(thumbX.roundToPx(), 0) }
                    .size(ThumbSize)
                    .background(thumb),
            )
        }
    }
}
