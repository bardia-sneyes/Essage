package com.essage.core.designsystem.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

private val TrackWidth = 52.dp
private val TrackHeight = 32.dp
private val ThumbSize = 26.dp
private val ThumbInset = 3.dp

/**
 * A pill switch. On, the track fills with the brand gradient and glows; the white thumb glides
 * across on a slightly bouncy spring and stretches a little while it travels.
 */
@Composable
fun EssageSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val travel = TrackWidth - ThumbInset * 2 - ThumbSize
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = EssageMotion.expressive<Float>().orSnap(reduced),
        label = "thumb",
    )
    val offColor = if (colors.isDark) Color(0x29FFFFFF) else Color(0x1F0B0B10)

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .alpha(if (enabled) 1f else 0.45f)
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
        val pill = RoundedCornerShape(50)
        Box(
            Modifier
                .size(TrackWidth, TrackHeight)
                .glow(pill, 12.dp, brush = colors.brand, offsetY = 3.dp, alpha = 0.25f * progress.coerceIn(0f, 1f))
                .background(offColor, pill)
                .drawBehind {
                    val p = progress.coerceIn(0f, 1f)
                    if (p > 0f) {
                        drawRoundRect(
                            brush = colors.brand,
                            alpha = p,
                            cornerRadius = CornerRadius(size.height / 2),
                        )
                    }
                }
                .padding(ThumbInset),
        ) {
            Box(
                Modifier
                    .offset { IntOffset((travel * progress).roundToPx(), 0) }
                    .size(ThumbSize)
                    .softShadow(CircleShape, EssageTheme.elevation.low, Color.Black)
                    .background(lerp(Color.White, colors.onAccent, progress.coerceIn(0f, 1f)), CircleShape),
            )
        }
    }
}
