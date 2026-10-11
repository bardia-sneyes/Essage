package com.essage.core.designsystem.theme

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Raw color values. A near-black canvas (or a cool off-white one), quiet neutrals and one brand
 * gradient: electric blue, violet, magenta. Components never use these directly; they go through
 * [EssageColors].
 */
object EssagePalette {
    // Dark canvas.
    val Void = Color(0xFF0A0A0B)
    val Night900 = Color(0xFF131316)
    val Night800 = Color(0xFF1B1B20)
    val Night700 = Color(0xFF26262D)
    val Mist = Color(0xFF8E8E9A)
    val Snow = Color(0xFFF4F4F6)

    // Light canvas.
    val Cloud = Color(0xFFF5F5F8)
    val White = Color(0xFFFFFFFF)
    val Cloud200 = Color(0xFFECECF1)
    val Slate = Color(0xFF5E5F6E)
    val Ink = Color(0xFF0B0B10)

    // The brand gradient. Deep enough that white text on any stop passes AA.
    val Electric = Color(0xFF3A5BFF)
    val Violet = Color(0xFF6C3BFF)
    val Magenta = Color(0xFFB02FD9)

    // Brighter versions, only for light that glows (aurora, halos), never under text.
    val ElectricGlow = Color(0xFF4F7DFF)
    val VioletGlow = Color(0xFF8E5CFF)
    val MagentaGlow = Color(0xFFF052D6)

    val Lilac = Color(0xFFA990FF)
    val Iris = Color(0xFF5530E6)

    val Coral = Color(0xFFFF5C72)
    val Crimson = Color(0xFFD42A48)
    val Mint = Color(0xFF34D399)
    val Emerald = Color(0xFF0F8A5F)
}

/**
 * Semantic color roles.
 *
 * [accent] is a fill: put [onAccent] content on it. Text drawn in the accent color on the
 * background uses [accentText]. [brand] is the gradient behind hero fills (outgoing bubbles, the
 * primary button); white text passes AA on every stop. [glass] is a translucent fill for frosted
 * surfaces, with [glassBorder] as its hairline and [glassHighlight] as the light catching its top
 * edge. [line] is a visible hairline, [lineSubtle] a barely-there divider.
 */
@Immutable
data class EssageColors(
    val background: Color,
    val surface: Color,
    val surfaceRaised: Color,
    val content: Color,
    val contentMuted: Color,
    val line: Color,
    val lineSubtle: Color,
    val accent: Color,
    val onAccent: Color,
    val accentText: Color,
    val danger: Color,
    val onDanger: Color,
    val isDark: Boolean,
    val brandStart: Color = EssagePalette.Electric,
    val brandMid: Color = EssagePalette.Violet,
    val brandEnd: Color = EssagePalette.Magenta,
    val glowStart: Color = EssagePalette.ElectricGlow,
    val glowMid: Color = EssagePalette.VioletGlow,
    val glowEnd: Color = EssagePalette.MagentaGlow,
    val glass: Color = Color.Transparent,
    /** Glass fill when nothing behind it can be blurred (before Android 12): more opaque. */
    val glassSolid: Color = Color.Transparent,
    val glassBorder: Color = Color.Transparent,
    val glassHighlight: Color = Color.Transparent,
    val incoming: Color = Color.Transparent,
    val success: Color = EssagePalette.Mint,
    val scrim: Color = Color(0x99000000),
    val shadow: Color = Color.Black,
) {
    val brandColors: List<Color> get() = listOf(brandStart, brandMid, brandEnd)
    val glowColors: List<Color> get() = listOf(glowStart, glowMid, glowEnd)

    /** The brand gradient running diagonally across whatever it fills. */
    val brand: Brush get() = Brush.linearGradient(brandColors)

    /** The brand gradient, sampled at [fraction] (0 = electric, 1 = magenta). */
    fun brandAt(fraction: Float): Color {
        val f = fraction.coerceIn(0f, 1f)
        return if (f < 0.5f) lerp(brandStart, brandMid, f * 2f) else lerp(brandMid, brandEnd, (f - 0.5f) * 2f)
    }
}

val DarkEssageColors = EssageColors(
    background = EssagePalette.Void,
    surface = EssagePalette.Night900,
    surfaceRaised = EssagePalette.Night800,
    content = EssagePalette.Snow,
    contentMuted = EssagePalette.Mist,
    line = Color(0x24FFFFFF),
    lineSubtle = Color(0x12FFFFFF),
    accent = EssagePalette.Violet,
    onAccent = EssagePalette.White,
    accentText = EssagePalette.Lilac,
    danger = EssagePalette.Coral,
    onDanger = EssagePalette.Void,
    isDark = true,
    glass = Color(0x99161619),
    glassSolid = Color(0xF7141417),
    glassBorder = Color(0x1FFFFFFF),
    glassHighlight = Color(0x33FFFFFF),
    incoming = EssagePalette.Night800,
    success = EssagePalette.Mint,
    scrim = Color(0xB3000000),
    shadow = Color.Black,
)

val LightEssageColors = EssageColors(
    background = EssagePalette.Cloud,
    surface = EssagePalette.White,
    surfaceRaised = EssagePalette.Cloud200,
    content = EssagePalette.Ink,
    contentMuted = EssagePalette.Slate,
    line = Color(0x1F0B0B10),
    lineSubtle = Color(0x0F0B0B10),
    accent = EssagePalette.Violet,
    onAccent = EssagePalette.White,
    accentText = EssagePalette.Iris,
    danger = EssagePalette.Crimson,
    onDanger = EssagePalette.White,
    isDark = false,
    glass = Color(0xB3FFFFFF),
    glassSolid = Color(0xF7FFFFFF),
    glassBorder = Color(0x140B0B10),
    glassHighlight = Color(0xFFFFFFFF),
    incoming = EssagePalette.White,
    success = EssagePalette.Emerald,
    scrim = Color(0x660B0B10),
    shadow = Color(0xFF1A1440),
)

/**
 * Material You variant: the neutral structure stays, the accent and the brand gradient come
 * from the wallpaper.
 */
@RequiresApi(Build.VERSION_CODES.S)
fun dynamicEssageColors(context: Context, dark: Boolean): EssageColors {
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val base = if (dark) DarkEssageColors else LightEssageColors
    val light = dynamicLightColorScheme(context)
    return base.copy(
        accent = light.primary,
        onAccent = light.onPrimary,
        accentText = scheme.primary,
        brandStart = light.primary,
        brandMid = lerp(light.primary, light.tertiary, 0.5f),
        brandEnd = light.tertiary,
        glowStart = scheme.primary,
        glowMid = scheme.secondary,
        glowEnd = scheme.tertiary,
    )
}

/** Maps our roles onto Material 3 so stock M3 components blend in. */
internal fun EssageColors.toMaterialColorScheme(): ColorScheme {
    val scheme = if (isDark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent,
        onPrimaryContainer = onAccent,
        secondary = accentText,
        onSecondary = background,
        secondaryContainer = surfaceRaised,
        onSecondaryContainer = content,
        tertiary = accentText,
        onTertiary = background,
        background = background,
        onBackground = content,
        surface = surface,
        onSurface = content,
        surfaceVariant = surfaceRaised,
        onSurfaceVariant = contentMuted,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceRaised,
        surfaceContainerHighest = surfaceRaised,
        inverseSurface = content,
        inverseOnSurface = background,
        outline = line,
        outlineVariant = lineSubtle,
        error = danger,
        onError = onDanger,
        scrim = scrim,
    )
}
