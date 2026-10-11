package com.essage.core.designsystem.theme

import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

enum class ThemeMode { System, Light, Dark }

internal val LocalEssageColors = staticCompositionLocalOf { DarkEssageColors }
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
    val reducedMotion = rememberAnimationsRemoved(context)
    val colors = target.animated(reducedMotion)
    val typography = DefaultEssageTypography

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
            CompositionLocalProvider(
                LocalContentColor provides colors.content,
                // Flat press fill instead of the Material ripple, set after MaterialTheme so it wins.
                LocalIndication provides FlatPressIndication,
                content = content,
            )
        }
    }
}

/**
 * Developer options / accessibility "Remove animations" sets the animator duration scale to 0.
 * Observed live, so flipping it while the app is open takes effect at once.
 */
@Composable
private fun rememberAnimationsRemoved(context: Context): Boolean {
    var removed by remember(context) { mutableStateOf(animationsRemoved(context)) }
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                removed = animationsRemoved(context)
            }
        }
        val uri = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        resolver.registerContentObserver(uri, false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return removed
}

private fun animationsRemoved(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** Crossfades every role when switching light/dark, instead of a hard cut. */
@Composable
private fun EssageColors.animated(reducedMotion: Boolean): EssageColors {
    val spec = EssageMotion.crossfade<Color>().orSnap(reducedMotion)

    @Composable
    fun Color.animate(label: String): Color {
        val value by animateColorAsState(this, spec, label = label)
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
