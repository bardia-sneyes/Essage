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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.essage.core.designsystem.theme.EssageTheme

/** The basic brutalist container: a flat fill with a visible border. No radius, no shadow. */
@Composable
fun Block(
    modifier: Modifier = Modifier,
    fill: Color = EssageTheme.colors.surface,
    contentColor: Color = contentColorFor(fill),
    border: Color? = EssageTheme.colors.line,
    borderWidth: Dp = EssageTheme.stroke.regular,
    contentPadding: PaddingValues = PaddingValues(EssageTheme.spacing.l),
    content: @Composable BoxScope.() -> Unit,
) {
    val bordered = if (border != null) Modifier.border(borderWidth, border) else Modifier
    Box(
        modifier = modifier
            .background(fill)
            .then(bordered)
            .padding(contentPadding),
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

/** A solid horizontal line. Use it to show structure instead of spacing things apart. */
@Composable
fun Rule(
    modifier: Modifier = Modifier,
    thickness: Dp = EssageTheme.stroke.regular,
    color: Color = EssageTheme.colors.line,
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
