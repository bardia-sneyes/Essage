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
 * Raw color values. Monochrome, in the spirit of Linear: a near-black canvas (or a near-white
 * one), surfaces that step up in quiet grays, hairlines of white or black at a few percent, and
 * gradients only as soft gray-to-white sheens. The one hue is a muted red, kept for errors.
 * Components never use these directly; they go through [EssageColors].
 */
object EssagePalette {
    // Dark canvas, from the floor up.
    val Void = Color(0xFF08090A)
    val Night900 = Color(0xFF101113)
    val Night800 = Color(0xFF16171A)
    val Night700 = Color(0xFF1C1D21)
    val Night600 = Color(0xFF26272B)

    // Dark-canvas text.
    val Snow = Color(0xFFF7F8F8)
    val Mist = Color(0xFF8A8F98)
    val Smoke = Color(0xFF62666D)

    // Light canvas.
    val Paper = Color(0xFFFBFBFC)
    val White = Color(0xFFFFFFFF)
    val Paper200 = Color(0xFFF1F2F4)
    val Paper300 = Color(0xFFE8E9EC)

    // Light-canvas text.
    val Ink = Color(0xFF0E0F11)
    val Slate = Color(0xFF62666D)
    val Ash = Color(0xFF8A8F98)

    // Sheens: the primary fill in dark (white to soft gray) and in light (graphite to black).
    val SheenLight = Color(0xFFFFFFFF)
    val SheenLightMid = Color(0xFFE4E5E8)
    val SheenLightEnd = Color(0xFFB9BCC2)
    val SheenDark = Color(0xFF3A3C42)
    val SheenDarkMid = Color(0xFF1F2024)
    val SheenDarkEnd = Color(0xFF08090A)

    // Soft gray light for the backdrop glow; never under text.
    val GlowBright = Color(0xFFC9CCD2)
    val GlowMid = Color(0xFF8A8F98)
    val GlowDim = Color(0xFF5B5F66)

    // The one hue: a muted red for failures, used sparingly.
    val Coral = Color(0xFFE5636B)
    val Crimson = Color(0xFFC23B44)
}

/**
 * Semantic color roles.
 *
 * [accent] is a fill: put [onAccent] content on it. Text drawn in the accent color on the
 * background uses [accentText]. [brand] is the sheen behind hero fills (outgoing bubbles, the
 * primary button): white to soft gray on the dark canvas, graphite to black on the light one, so
 * the primary action is always the highest-contrast thing on screen. [onAccent] passes AA on
 * every stop. [contentSubtle] is a third, quieter text level. [glass] is a translucent fill for frosted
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
    val brandStart: Color = EssagePalette.SheenLight,
    val brandMid: Color = EssagePalette.SheenLightMid,
    val brandEnd: Color = EssagePalette.SheenLightEnd,
    val glowStart: Color = EssagePalette.GlowBright,
    val glowMid: Color = EssagePalette.GlowMid,
    val glowEnd: Color = EssagePalette.GlowDim,
    val contentSubtle: Color = EssagePalette.Smoke,
    val glass: Color = Color.Transparent,
    /** Glass fill when nothing behind it can be blurred (before Android 12): more opaque. */
    val glassSolid: Color = Color.Transparent,
    val glassBorder: Color = Color.Transparent,
    val glassHighlight: Color = Color.Transparent,
    val incoming: Color = Color.Transparent,
    val success: Color = EssagePalette.Snow,
    val scrim: Color = Color(0x99000000),
    val shadow: Color = Color.Black,
) {
    val brandColors: List<Color> get() = listOf(brandStart, brandMid, brandEnd)
    val glowColors: List<Color> get() = listOf(glowStart, glowMid, glowEnd)

    /** The brand sheen running diagonally across whatever it fills. */
    val brand: Brush get() = Brush.linearGradient(brandColors)

    /** The brand sheen, sampled at [fraction] (0 = its brightest stop in dark, its lightest in light). */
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
    line = Color(0x1AFFFFFF),
    lineSubtle = Color(0x0FFFFFFF),
    accent = EssagePalette.Snow,
    onAccent = EssagePalette.Void,
    accentText = EssagePalette.Snow,
    danger = EssagePalette.Coral,
    onDanger = EssagePalette.Void,
    isDark = true,
    brandStart = EssagePalette.SheenLight,
    brandMid = EssagePalette.SheenLightMid,
    brandEnd = EssagePalette.SheenLightEnd,
    glowStart = EssagePalette.GlowBright,
    glowMid = EssagePalette.GlowMid,
    glowEnd = EssagePalette.GlowDim,
    contentSubtle = EssagePalette.Smoke,
    glass = Color(0x99101113),
    glassSolid = Color(0xF70F1012),
    glassBorder = Color(0x17FFFFFF),
    glassHighlight = Color(0x2EFFFFFF),
    incoming = EssagePalette.Night700,
    success = EssagePalette.Snow,
    scrim = Color(0xB3000000),
    shadow = Color.Black,
)

val LightEssageColors = EssageColors(
    background = EssagePalette.Paper,
    surface = EssagePalette.White,
    surfaceRaised = EssagePalette.Paper200,
    content = EssagePalette.Ink,
    contentMuted = EssagePalette.Slate,
    line = Color(0x14000000),
    lineSubtle = Color(0x0F000000),
    accent = EssagePalette.Ink,
    onAccent = EssagePalette.White,
    accentText = EssagePalette.Ink,
    danger = EssagePalette.Crimson,
    onDanger = EssagePalette.White,
    isDark = false,
    brandStart = EssagePalette.SheenDark,
    brandMid = EssagePalette.SheenDarkMid,
    brandEnd = EssagePalette.SheenDarkEnd,
    glowStart = EssagePalette.GlowMid,
    glowMid = EssagePalette.GlowBright,
    glowEnd = EssagePalette.GlowMid,
    contentSubtle = EssagePalette.Ash,
    glass = Color(0xB8FFFFFF),
    glassSolid = Color(0xF7FFFFFF),
    glassBorder = Color(0x12000000),
    glassHighlight = Color(0xFFFFFFFF),
    incoming = EssagePalette.White,
    success = EssagePalette.Ink,
    scrim = Color(0x66000000),
    shadow = Color(0xFF000000),
)

/**
 * Material You variant, opt-in only ("Wallpaper accent"): the neutral structure stays, the
 * accent and the brand sheen come from the wallpaper.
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
