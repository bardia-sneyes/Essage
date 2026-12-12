package com.essage.core.designsystem.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits

/**
 * Pairs of colors an avatar gradient runs between. Each is deep enough for white initials.
 * A name always lands on the same pair.
 */
private val AvatarGradients = listOf(
    Color(0xFF5B5F66) to Color(0xFF2B2D32),
    Color(0xFF6E727A) to Color(0xFF3A3C42),
    Color(0xFF4A4D53) to Color(0xFF1F2024),
    Color(0xFF7C8088) to Color(0xFF4A4D53),
    Color(0xFF3F4247) to Color(0xFF18191C),
    Color(0xFF666A71) to Color(0xFF2E3035),
    Color(0xFF52555B) to Color(0xFF26282C),
    Color(0xFF74787F) to Color(0xFF3F4247),
)

/** The gradient an avatar for [name] is filled with. */
fun avatarBrush(name: String): Brush {
    val (start, end) = avatarGradient(name)
    return Brush.linearGradient(listOf(start, end))
}

/**
 * The two stops of [name]'s avatar gradient, for drawing it outside Compose (e.g. a notification
 * icon). A bare number gets the neutral "#" gradient, like [Monogram].
 */
fun avatarGradient(name: String): Pair<Color, Color> {
    if (initialsOf(name) == "#") return NumberGradient
    val key = name.trim().lowercase()
    return AvatarGradients[Math.floorMod(key.hashCode(), AvatarGradients.size)]
}

private val NumberGradient = Color(0xFF34363B) to Color(0xFF1A1B1E)

/**
 * A business's avatar: [image], already laid out for the circle, on [plate]. With [initials] the
 * business has no usable logo, so its initials show on its color instead.
 */
@Immutable
class AvatarLogo(val plate: Color, val image: ImageBitmap?, val initials: Boolean = false)

/**
 * A round stand-in for a contact photo: up to two initials, or # for a bare number, on a
 * gradient picked from the name. [accent] rings it in the brand gradient (unread). With a [logo]
 * it shows that instead of the initials.
 */
@Composable
fun Monogram(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    accent: Boolean = false,
    logo: AvatarLogo? = null,
) {
    val colors = EssageTheme.colors
    val initials = remember(name) { initialsOf(name) }
    val fill = remember(name, initials) {
        if (initials == "#") Brush.linearGradient(NumberGradient.toList()) else avatarBrush(name)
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
                .then(if (logo != null) Modifier.background(logo.plate, CircleShape) else Modifier.background(fill, CircleShape))
                // A white plate on a white screen still needs an edge.
                .then(
                    if (logo != null) {
                        Modifier.clip(CircleShape)
                    } else {
                        Modifier.border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.Transparent)), CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (logo != null) {
                logo.image?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.fillMaxSize(), filterQuality = FilterQuality.High) }
                Box(Modifier.fillMaxSize().border(1.dp, if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.10f), CircleShape))
            }
            if (logo == null || logo.initials) {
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
                    color = if (logo == null) Color.White else inkOn(logo.plate),
                )
            }
        }
    }
}

/** Black or white, whichever reads better on [plate]. */
fun inkOn(plate: Color): Color = if (plate.luminance() > 0.18f) Color(0xFF111113) else Color.White

private const val INITIALS_RATIO = 17f / 44f

/** Up to two initials of [name], or # when it does not start with a letter (a bare number). */
fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val first = words.firstOrNull()?.firstOrNull() ?: return "#"
    if (!first.isLetter()) return "#"
    val initials = words.take(2)
        .mapNotNull { word -> word.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar() }
    // Side by side, Arabic-script letters would join into one cursive fragment; ZWNJ keeps them apart.
    val separator = if (initials.size == 2 && initials.all { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.ARABIC }) {
        "\u200C"
    } else {
        ""
    }
    return initials.joinToString(separator)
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
                .background(Brush.linearGradient(listOf(Color(0xFF8A8F98), Color(0xFF4A4D53))), CircleShape),
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .size(small)
                .border(2.dp, colors.background, CircleShape)
                .background(if (accent) colors.brand else Brush.linearGradient(listOf(Color(0xFF7C8088), Color(0xFF3F4247))), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = localDigits(if (count > 9) "9+" else count.toString()),
                style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
                color = if (accent) colors.onAccent else Color.White,
            )
        }
    }
}
