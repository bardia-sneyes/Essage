package com.essage.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import com.essage.core.designsystem.theme.EssageTheme

/**
 * The basic container: a softly rounded card on a hairline border with a gentle shadow under
 * it. [border] null drops the hairline; [elevated] false drops the shadow.
 */
@Composable
fun Block(
    modifier: Modifier = Modifier,
    fill: Color = EssageTheme.colors.surface,
    contentColor: Color = contentColorFor(fill),
    border: Color? = EssageTheme.colors.lineSubtle,
    borderWidth: Dp = EssageTheme.stroke.hairline,
    contentPadding: PaddingValues = PaddingValues(EssageTheme.spacing.l),
    shape: Shape = EssageTheme.shapes.l,
    elevated: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = EssageTheme.colors
    val bordered = if (border != null) Modifier.border(borderWidth, border, shape) else Modifier
    Box(
        modifier = modifier
            .softShadow(shape, EssageTheme.elevation.low, colors.shadow, enabled = elevated)
            .clip(shape)
            .background(fill)
            .then(bordered)
            .padding(contentPadding),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/** A quiet horizontal divider. */
@Composable
fun Rule(
    modifier: Modifier = Modifier,
    thickness: Dp = EssageTheme.stroke.hairline,
    color: Color = EssageTheme.colors.lineSubtle,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(thickness)
            .background(color),
    )
}

/** Picks the readable content color for one of the theme's fills. */
@Composable
fun contentColorFor(fill: Color): Color {
    val colors = EssageTheme.colors
    return when (fill) {
        colors.accent -> colors.onAccent
        colors.danger -> colors.onDanger
        colors.content -> colors.background
        else -> colors.content
    }
}
