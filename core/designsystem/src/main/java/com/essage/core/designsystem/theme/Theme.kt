package com.essage.core.designsystem.theme

import android.content.Context
import android.database.ContentObserver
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

enum class ThemeMode { System, Light, Dark }

internal val LocalEssageColors = staticCompositionLocalOf { DarkEssageColors }
private val LocalEssageTypography = staticCompositionLocalOf { DefaultEssageTypography }
private val LocalEssageSpacing = staticCompositionLocalOf { EssageSpacing() }
private val LocalEssageStroke = staticCompositionLocalOf { EssageStroke() }
private val LocalEssageShapes = staticCompositionLocalOf { EssageShapes() }
private val LocalEssageElevation = staticCompositionLocalOf { EssageElevation() }
internal val LocalReducedMotion = staticCompositionLocalOf { false }

object EssageTheme {
    val colors: EssageColors
        @Composable @ReadOnlyComposable get() = LocalEssageColors.current
    val typography: EssageTypography
        @Composable @ReadOnlyComposable get() = LocalEssageTypography.current
    val spacing: EssageSpacing
        @Composable @ReadOnlyComposable get() = LocalEssageSpacing.current
    val stroke: EssageStroke
        @Composable @ReadOnlyComposable get() = LocalEssageStroke.current
    val shapes: EssageShapes
        @Composable @ReadOnlyComposable get() = LocalEssageShapes.current
    val elevation: EssageElevation
        @Composable @ReadOnlyComposable get() = LocalEssageElevation.current

    /** True when the user turned animations off in system settings. */
    val reducedMotion: Boolean
        @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
}

// Soft, generous corners on every stock Material surface too.
private val SoftShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Biggest combined font scale (system setting times [textScale]) the app lays out for. Past this
 * the layouts stop growing rather than break.
 */
const val MaxFontScale = 2.4f

/**
 * The font scale to use when the system scale is [systemFontScale] and the user picked
 * [textScale] in Essage's own text size setting. The two multiply, capped at [MaxFontScale].
 */
fun combinedFontScale(systemFontScale: Float, textScale: Float): Float =
    (systemFontScale * textScale).coerceIn(0.5f, MaxFontScale)

/**
 * @param textScale Essage's own text size multiplier (1 = as the system says), applied on top of
 * the system font scale to the whole app, bubbles and popups included.
 */
@Composable
fun EssageTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    textScale: Float = 1f,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val target = if (darkTheme) DarkEssageColors else LightEssageColors
    val outer = LocalDensity.current
    val density = remember(outer.density, outer.fontScale, textScale) {
        Density(outer.density, combinedFontScale(outer.fontScale, textScale))
    }
    val reducedMotion = rememberAnimationsRemoved(context)
    val colors = target.animated(reducedMotion)
    // With the app in Persian most text is Persian: Vazirmatn leads the chain.
    val persianFirst = LocalConfiguration.current.locales[0]?.language == "fa"
    val typography = remember(context, persianFirst) { essageTypography(EssageFonts.withPersianFallback(context, persianFirst)) }

    CompositionLocalProvider(
        LocalEssageColors provides colors,
        LocalEssageTypography provides typography,
        LocalReducedMotion provides reducedMotion,
        LocalDensity provides density,
    ) {
        MaterialTheme(
            colorScheme = colors.toMaterialColorScheme(),
            typography = typography.toMaterialTypography(),
            shapes = SoftShapes,
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colors.content,
                // Spring press-scale instead of the Material ripple, set after MaterialTheme so it wins.
                LocalIndication provides SoftPressIndication,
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
        brandStart = brandStart.animate("brandStart"),
        brandMid = brandMid.animate("brandMid"),
        brandEnd = brandEnd.animate("brandEnd"),
        glowStart = glowStart,
        glowMid = glowMid,
        glowEnd = glowEnd,
        contentSubtle = contentSubtle.animate("contentSubtle"),
        glass = glass.animate("glass"),
        glassSolid = glassSolid.animate("glassSolid"),
        glassBorder = glassBorder.animate("glassBorder"),
        glassHighlight = glassHighlight.animate("glassHighlight"),
        incoming = incoming.animate("incoming"),
        success = success.animate("success"),
        scrim = scrim,
        shadow = shadow,
    )
}
