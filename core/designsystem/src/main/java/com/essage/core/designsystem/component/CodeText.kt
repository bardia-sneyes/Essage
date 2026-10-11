package com.essage.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme

/**
 * A one-time code, one boxed mono character per cell. When the code changes, each
 * character rolls to its new value, staggered by its own spring.
 */
@Composable
fun CodeText(
    code: String,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Row(
        modifier = modifier.semantics { contentDescription = code.toCharArray().joinToString(" ") },
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        code.forEachIndexed { index, char ->
            Box(
                modifier = Modifier
                    .border(EssageTheme.stroke.regular, colors.line)
                    .clipToBounds()
                    .padding(horizontal = spacing.s - spacing.xxs, vertical = spacing.xs),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = char,
                    transitionSpec = {
                        val stiffness = 900f - index * 80f
                        val spec = spring<IntOffset>(
                            dampingRatio = 0.8f,
                            stiffness = stiffness.coerceAtLeast(300f),
                        )
                        (slideInVertically(spec) { it } + fadeIn(EssageMotion.snappy()))
                            .togetherWith(slideOutVertically(spec) { -it } + fadeOut(EssageMotion.snappy()))
                    },
                    label = "codeChar",
                ) { target ->
                    Text(
                        text = target.toString(),
                        style = EssageTheme.typography.code,
                        color = colors.content,
                    )
                }
            }
        }
    }
}
