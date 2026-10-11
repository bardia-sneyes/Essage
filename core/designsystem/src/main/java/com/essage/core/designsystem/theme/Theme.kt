package com.essage.core.designsystem.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

enum class ThemeMode { System, Light, Dark }

private val LocalEssageColors = staticCompositionLocalOf { DarkEssageColors }
private val LocalEssageTypography = staticCompositionLocalOf { DefaultEssageTypography }
private val LocalEssageSpacing = staticCompositionLocalOf { EssageSpacing() }
private val LocalEssageStroke = staticCompositionLocalOf { EssageStroke() }
private val LocalReducedMotion = staticCompositionLocalOf { false }

object EssageTheme {
    val colors: EssageColors
        @Composable @ReadOnlyComposable get() = LocalEssageColors.current
    val typography: EssageTypography
        @Composable @ReadOnlyComposable get() = LocalEssageTypography.current
    val spacing: EssageSpacing
        @Composable @ReadOnlyComposable get() = LocalEssageSpacing.current
    val stroke: EssageStroke
        @Composable @ReadOnlyComposable get() = LocalEssageStroke.current

    /** True when the user turned animations off in system settings. */
    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
}

// No rounded corners anywhere. Hard edges are the identity.
private val SquareShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

/**
 * @param dynamicColor take the accent from the wallpaper (Android 12+). Off by default:
 * the black/paper + signal look is Essage's own identity.
 */
@Composable
fun EssageTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val target = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicEssageColors(context, darkTheme)
        darkTheme -> DarkEssageColors
        else -> LightEssageColors
    }
    val colors = target.animated()
    val typography = DefaultEssageTypography
    val reducedMotion = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    CompositionLocalProvider(
        LocalEssageColors provides colors,
        LocalEssageTypography provides typography,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = colors.toMaterialColorScheme(),
            typography = typography.toMaterialTypography(),
            shapes = SquareShapes,
        ) {
            CompositionLocalProvider(LocalContentColor provides colors.content, content = content)
        }
    }
}

/** Crossfades every role when switching light/dark, instead of a hard cut. */
@Composable
private fun EssageColors.animated(): EssageColors {
    @Composable
    fun Color.animate(label: String): Color {
        val value by animateColorAsState(this, EssageMotion.crossfade(), label = label)
        return value
    }
    return EssageColors(
        background = background.animate("background"),
        surface = surface.animate("surface"),
        surfaceRaised = surfaceRaised.animate("surfaceRaised"),
        content = content.animate("content"),
        contentMuted = contentMuted.animate("contentMuted"),
        line = line.animate("line"),
        lineSubtle = lineSubtle.animate("lineSubtle"),
        accent = accent.animate("accent"),
        onAccent = onAccent.animate("onAccent"),
        accentText = accentText.animate("accentText"),
        danger = danger.animate("danger"),
        onDanger = onDanger.animate("onDanger"),
        isDark = isDark,
    )
}
