package com.essage.core.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.R

// Both are variable fonts; each Font entry pins the weight axis.
val Grotesk = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Light),
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold),
)

val Mono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold),
    Font(R.font.jetbrains_mono, FontWeight.ExtraBold),
)

/**
 * Grotesk for UI, mono for anything machine-like: codes, timestamps, numbers, labels.
 * [label] is meant to be set in uppercase.
 */
@Immutable
data class EssageTypography(
    val display: TextStyle,
    val headline: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
    val mono: TextStyle,
    val code: TextStyle,
)

val DefaultEssageTypography = EssageTypography(
    display = TextStyle(
        fontFamily = Grotesk,
        fontWeight = FontWeight.Bold,
        fontSize = 56.sp,
        lineHeight = 54.sp,
        letterSpacing = (-0.04).em,
    ),
    headline = TextStyle(
        fontFamily = Grotesk,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.03).em,
    ),
    title = TextStyle(
        fontFamily = Grotesk,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.01).em,
    ),
    body = TextStyle(
        fontFamily = Grotesk,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyStrong = TextStyle(
        fontFamily = Grotesk,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    label = TextStyle(
        fontFamily = Mono,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.08.em,
    ),
    caption = TextStyle(
        fontFamily = Mono,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    mono = TextStyle(
        fontFamily = Mono,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    code = TextStyle(
        fontFamily = Mono,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
)

/** Same faces on every Material slot, so stock M3 components don't fall back to Roboto. */
internal fun EssageTypography.toMaterialTypography(): Typography {
    val base = Typography()
    fun TextStyle.grotesk() = copy(fontFamily = Grotesk)
    return Typography(
        displayLarge = display,
        displayMedium = base.displayMedium.grotesk().copy(fontWeight = FontWeight.Bold),
        displaySmall = base.displaySmall.grotesk().copy(fontWeight = FontWeight.Bold),
        headlineLarge = headline,
        headlineMedium = base.headlineMedium.grotesk().copy(fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.grotesk().copy(fontWeight = FontWeight.Bold),
        titleLarge = title,
        titleMedium = base.titleMedium.grotesk(),
        titleSmall = base.titleSmall.grotesk(),
        bodyLarge = body,
        bodyMedium = base.bodyMedium.grotesk(),
        bodySmall = base.bodySmall.grotesk(),
        labelLarge = label,
        labelMedium = base.labelMedium.copy(fontFamily = Mono),
        labelSmall = base.labelSmall.copy(fontFamily = Mono),
    )
}
