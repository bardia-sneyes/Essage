package com.essage.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme

/** Square stand-in for a contact photo: up to two initials, or # for a bare number. */
@Composable
fun Monogram(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    val fill = if (accent) colors.accent else colors.surfaceRaised
    Box(
        modifier = modifier
            .size(size)
            .background(fill)
            .border(EssageTheme.stroke.regular, colors.line),
        contentAlignment = Alignment.Center,
    ) {
        // Sized from the square, not the system font scale, so two initials always fit inside it
        // (20sp in the default 44dp square).
        val glyph = with(LocalDensity.current) { (size * INITIALS_RATIO).toSp() }
        Text(
            text = initialsOf(name),
            style = EssageTheme.typography.title.copy(fontSize = glyph, lineHeight = glyph * 1.2f),
            maxLines = 1,
            color = if (accent) colors.onAccent else colors.content,
        )
    }
}

private const val INITIALS_RATIO = 20f / 44f

internal fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val first = words.firstOrNull()?.firstOrNull() ?: return "#"
    if (!first.isLetter()) return "#"
    return words.take(2)
        .mapNotNull { word -> word.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar() }
        .joinToString("")
}

/** A group thread: two offset slabs, the front one carrying the head count. */
@Composable
fun GroupMonogram(
    count: Int,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    val stroke = EssageTheme.stroke
    val offset = size / 6
    Box(modifier.size(size)) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(size - offset)
                .background(colors.surface)
                .border(stroke.regular, colors.line),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .size(size - offset)
                .background(if (accent) colors.accent else colors.surfaceRaised)
                .border(stroke.regular, colors.line),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (count > 9) "9+" else count.toString(),
                style = EssageTheme.typography.label,
                color = if (accent) colors.onAccent else colors.content,
            )
        }
    }
}
