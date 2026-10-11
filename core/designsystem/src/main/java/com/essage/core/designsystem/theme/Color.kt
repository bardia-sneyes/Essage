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
import androidx.compose.ui.graphics.Color

/**
 * Raw color values. Mostly monochrome, one loud accent ([Signal]).
 * Components never use these directly; they go through [EssageColors].
 */
object EssagePalette {
    val Black = Color(0xFF000000)
    val Ink = Color(0xFF0B0B0B)
    val Graphite900 = Color(0xFF111111)
    val Graphite800 = Color(0xFF1B1B1B)
    val Graphite700 = Color(0xFF2E2E2E)
    val Graphite500 = Color(0xFF8C8C8C)
    val Bone = Color(0xFFF2F2F2)

    val Paper = Color(0xFFF3F1EC)
    val PaperWhite = Color(0xFFFFFFFF)
    val PaperShade = Color(0xFFE6E3DC)
    val PaperLine = Color(0xFFCFCBC2)
    val Stone = Color(0xFF5E5C57)

    val Signal = Color(0xFFCCFF00)
    val SignalDeep = Color(0xFF4A5C00)

    val Alarm = Color(0xFFFF3B1F)
    val AlarmDeep = Color(0xFFC81E00)
}

/**
 * Semantic color roles.
 *
 * [accent] is a fill: put [onAccent] content on it. Text drawn in the accent color on the
 * background uses [accentText], because the raw accent is unreadable on paper white.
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
)

val DarkEssageColors = EssageColors(
    background = EssagePalette.Black,
    surface = EssagePalette.Graphite900,
    surfaceRaised = EssagePalette.Graphite800,
    content = EssagePalette.Bone,
    contentMuted = EssagePalette.Graphite500,
    line = EssagePalette.Bone,
    lineSubtle = EssagePalette.Graphite700,
    accent = EssagePalette.Signal,
    onAccent = EssagePalette.Ink,
    accentText = EssagePalette.Signal,
    danger = EssagePalette.Alarm,
    onDanger = EssagePalette.Black,
    isDark = true,
)

val LightEssageColors = EssageColors(
    background = EssagePalette.Paper,
    surface = EssagePalette.PaperWhite,
    surfaceRaised = EssagePalette.PaperShade,
    content = EssagePalette.Ink,
    contentMuted = EssagePalette.Stone,
    line = EssagePalette.Ink,
    lineSubtle = EssagePalette.PaperLine,
    accent = EssagePalette.Signal,
    onAccent = EssagePalette.Ink,
    accentText = EssagePalette.SignalDeep,
    danger = EssagePalette.AlarmDeep,
    onDanger = EssagePalette.PaperWhite,
    isDark = false,
)

/**
 * Material You variant: the monochrome structure stays, only the accent comes from the wallpaper.
 */
@RequiresApi(Build.VERSION_CODES.S)
fun dynamicEssageColors(context: Context, dark: Boolean): EssageColors {
    val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val base = if (dark) DarkEssageColors else LightEssageColors
    return base.copy(
        accent = scheme.primaryContainer,
        onAccent = scheme.onPrimaryContainer,
        accentText = scheme.primary,
    )
}

/** Maps our roles onto Material 3 so stock M3 components blend in. */
internal fun EssageColors.toMaterialColorScheme(): ColorScheme {
    val scheme = if (isDark) darkColorScheme() else lightColorScheme()
    return scheme.copy(
        primary = content,
        onPrimary = background,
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
        scrim = EssagePalette.Black,
    )
}
