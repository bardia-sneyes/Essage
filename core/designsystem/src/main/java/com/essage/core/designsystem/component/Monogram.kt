package com.essage.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme

/**
 * Pairs of colors an avatar gradient runs between. Each is deep enough for white initials.
 * A name always lands on the same pair.
 */
private val AvatarGradients = listOf(
    Color(0xFF3A5BFF) to Color(0xFF7B3BFF),
    Color(0xFF6C3BFF) to Color(0xFFB02FD9),
    Color(0xFFB02FD9) to Color(0xFFE0457B),
    Color(0xFFD9485F) to Color(0xFFE8833A),
    Color(0xFF0F8F7A) to Color(0xFF2B6FD9),
    Color(0xFF2563EB) to Color(0xFF06A3C4),
    Color(0xFF7C3AED) to Color(0xFF2563EB),
    Color(0xFF0E9F6E) to Color(0xFF65A30D),
)

/** The gradient an avatar for [name] is filled with. */
fun avatarBrush(name: String): Brush {
    val key = name.trim().lowercase()
    val (start, end) = AvatarGradients[Math.floorMod(key.hashCode(), AvatarGradients.size)]
    return Brush.linearGradient(listOf(start, end))
}

/**
 * A round stand-in for a contact photo: up to two initials, or # for a bare number, on a
 * gradient picked from the name. [accent] rings it in the brand gradient (unread).
 */
@Composable
fun Monogram(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    val initials = remember(name) { initialsOf(name) }
    val fill = remember(name, initials) {
        if (initials == "#") Brush.linearGradient(listOf(Color(0xFF3B3B46), Color(0xFF24242B))) else avatarBrush(name)
    }
    val ring = if (accent) {
        Modifier.border(2.dp, colors.brand, CircleShape).padding(3.dp)
    } else {
        Modifier
    }
    Box(modifier.size(size).then(ring), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .background(fill, CircleShape)
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // Sized from the circle, not the system font scale, so two initials always fit inside it.
            val inner = if (accent) size - 10.dp else size
            val glyph = with(LocalDensity.current) { (inner * INITIALS_RATIO).toSp() }
            Text(
                text = initials,
                style = EssageTheme.typography.title.copy(
                    fontSize = glyph,
                    lineHeight = glyph * 1.2f,
                    fontFamily = EssageTheme.typography.fonts.semiBold,
                    fontWeight = FontWeight.SemiBold,
                ),
                maxLines = 1,
                color = Color.White,
            )
        }
    }
}

private const val INITIALS_RATIO = 17f / 44f

internal fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val first = words.firstOrNull()?.firstOrNull() ?: return "#"
    if (!first.isLetter()) return "#"
    return words.take(2)
        .mapNotNull { word -> word.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar() }
        .joinToString("")
}

/** A group thread: two overlapping circles, the front one carrying the head count. */
@Composable
fun GroupMonogram(
    count: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accent: Boolean = false,
) {
    val colors = EssageTheme.colors
    val small = size * 0.72f
    Box(modifier.size(size)) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(small)
                .background(Brush.linearGradient(listOf(Color(0xFF0F8F7A), Color(0xFF2B6FD9))), CircleShape),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .size(small)
                .border(2.dp, colors.background, CircleShape)
                .background(if (accent) colors.brand else Brush.linearGradient(listOf(Color(0xFF6C3BFF), Color(0xFFB02FD9))), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (count > 9) "9+" else count.toString(),
                style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
                color = Color.White,
            )
        }
    }
}
