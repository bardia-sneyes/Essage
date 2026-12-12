package com.essage.core.designsystem.theme

import android.content.Context
import android.graphics.fonts.FontStyle
import android.util.Log
import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.R
import java.io.IOException
import android.graphics.Typeface as AndroidTypeface
import android.graphics.fonts.Font as AndroidFont
import android.graphics.fonts.FontFamily as AndroidFontFamily
import androidx.compose.ui.text.font.Typeface as ComposeTypeface

/**
 * Inter (variable) for everything: the text cut at small sizes, the display cut ("Inter Display",
 * the same file at optical size 32) for headlines. Persian and Arabic come from Estedad.
 *
 * Estedad is chained in as a glyph fallback, but some phones (Samsung's) put their own Arabic
 * font ahead of an app's fallbacks, so it can't be relied on alone: with the app in Persian the
 * chain starts with Estedad instead, and Persian runs in what people write (messages, names, the
 * text field) carry [persian] directly as a span (see [withPersianFont]).
 *
 * Compose picks one typeface per weight, so each weight is its own family here.
 */
@Immutable
class EssageFonts(
    val regular: FontFamily,
    val medium: FontFamily,
    val semiBold: FontFamily,
    val bold: FontFamily,
    val displaySemiBold: FontFamily,
    val displayBold: FontFamily,
    /** Estedad alone, every weight: set directly on Persian runs. */
    val persian: FontFamily = Persian,
) {
    /** The text family matching [weight]. */
    fun text(weight: FontWeight): FontFamily = when {
        weight.weight >= 700 -> bold
        weight.weight >= 600 -> semiBold
        weight.weight >= 500 -> medium
        else -> regular
    }

    companion object {
        private const val TEXT_OPSZ = 14f
        private const val DISPLAY_OPSZ = 32f

        /** A touch over regular: the teeth of Persian letters are finer than Latin strokes at text sizes. */
        private const val PERSIAN_REGULAR = 440

        private fun resourceFamily(weight: Int, opsz: Float) = FontFamily(
            Font(
                R.font.inter,
                FontWeight(weight),
                variationSettings = FontVariation.Settings(
                    FontVariation.weight(weight),
                    FontVariation.Setting("opsz", opsz),
                ),
            ),
        )

        private fun persianFont(weight: Int) = Font(
            R.font.estedad,
            FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
        )

        val Persian = FontFamily(persianFont(400), persianFont(500), persianFont(600), persianFont(700))

        /** Inter only, resolved by Compose; Arabic script falls back to the system font. */
        val Default = EssageFonts(
            regular = resourceFamily(400, TEXT_OPSZ),
            medium = resourceFamily(500, TEXT_OPSZ),
            semiBold = resourceFamily(600, TEXT_OPSZ),
            bold = resourceFamily(700, TEXT_OPSZ),
            displaySemiBold = resourceFamily(600, DISPLAY_OPSZ),
            displayBold = resourceFamily(700, DISPLAY_OPSZ),
        )

        @Volatile
        private var cached: EssageFonts? = null

        /** Platform font families by (file, weight, opsz); guarded by the companion's lock. */
        private val androidFamilies = HashMap<Triple<Int, Int, Float?>, AndroidFontFamily>()

        @Volatile
        private var cachedPersianFirst: EssageFonts? = null

        /**
         * Inter with Estedad chained in for Arabic script; [Default] if the platform refuses.
         * [persianFirst] (the app in Persian) starts the chain with Estedad and falls back to Inter.
         */
        fun withPersianFallback(context: Context, persianFirst: Boolean = false): EssageFonts = synchronized(androidFamilies) {
            (if (persianFirst) cachedPersianFirst else cached)?.let { return it }
            val built = try {
                val resources = context.applicationContext?.resources ?: context.resources
                // Each bundled file is read once per weight and shared by every family and both
                // chain orders (a display weight and a text weight differ only in opsz, and
                // Estedad has no opsz at all), instead of once per family.
                fun singleFont(res: Int, weight: Int, opsz: Float?): AndroidFontFamily = androidFamilies.getOrPut(Triple(res, weight, opsz)) {
                    val axes = buildString {
                        append("'wght' ").append(weight)
                        if (opsz != null) append(", 'opsz' ").append(opsz)
                    }
                    AndroidFontFamily.Builder(
                        AndroidFont.Builder(resources, res)
                            .setWeight(weight)
                            .setFontVariationSettings(axes)
                            .build(),
                    ).build()
                }
                fun family(weight: Int, opsz: Float): FontFamily {
                    val latin = singleFont(R.font.inter, weight, opsz)
                    val persian = singleFont(R.font.estedad, if (persianFirst && weight == 400) PERSIAN_REGULAR else weight, null)
                    val typeface = AndroidTypeface.CustomFallbackBuilder(if (persianFirst) persian else latin)
                        .addCustomFallback(if (persianFirst) latin else persian)
                        .setSystemFallback("sans-serif")
                        .setStyle(FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
                        .build()
                    return FontFamily(ComposeTypeface(typeface))
                }
                EssageFonts(
                    regular = family(400, TEXT_OPSZ),
                    medium = family(500, TEXT_OPSZ),
                    semiBold = family(600, TEXT_OPSZ),
                    bold = family(700, TEXT_OPSZ),
                    displaySemiBold = family(600, DISPLAY_OPSZ),
                    displayBold = family(700, DISPLAY_OPSZ),
                )
            } catch (e: IOException) {
                Log.w("EssageFonts", "Bundled fonts unreadable, using Compose resource fonts", e)
                Default
            } catch (e: IllegalArgumentException) {
                Log.w("EssageFonts", "Font fallback chain refused, using Compose resource fonts", e)
                Default
            }
            if (persianFirst) cachedPersianFirst = built else cached = built
            built
        }
    }
}

/** Tabular figures: times, counts and codes keep their width as digits change. */
private const val TABULAR = "tnum"

/**
 * The type scale. Headlines are tight-tracked display cuts; body copy is Inter at 15-16sp.
 * [label] is a small medium-weight UI label in sentence case (not uppercase). [caption],
 * [mono] and [code] use tabular figures: they carry times, counts and codes, but stay
 * proportional for letters, so nothing reads as a terminal.
 */
@Immutable
data class EssageTypography(
    val display: TextStyle,
    val headline: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    /** Secondary body text: a row's preview, a card's supporting line (15/21). */
    val bodySmall: TextStyle,
    val label: TextStyle,
    /** A detail line under a title, a step larger than [caption] (13/18). */
    val detail: TextStyle,
    val caption: TextStyle,
    val mono: TextStyle,
    val code: TextStyle,
    val fonts: EssageFonts = EssageFonts.Default,
)

fun essageTypography(fonts: EssageFonts): EssageTypography = EssageTypography(
    display = TextStyle(
        fontFamily = fonts.displayBold,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.035).em,
    ),
    headline = TextStyle(
        fontFamily = fonts.displayBold,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.03).em,
    ),
    title = TextStyle(
        fontFamily = fonts.displaySemiBold,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.015).em,
    ),
    body = TextStyle(
        fontFamily = fonts.regular,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.006).em,
    ),
    bodyStrong = TextStyle(
        fontFamily = fonts.semiBold,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.008).em,
    ),
    bodySmall = TextStyle(
        fontFamily = fonts.regular,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.004).em,
    ),
    label = TextStyle(
        fontFamily = fonts.medium,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = (-0.003).em,
        fontFeatureSettings = TABULAR,
    ),
    detail = TextStyle(
        fontFamily = fonts.regular,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontFeatureSettings = TABULAR,
    ),
    caption = TextStyle(
        fontFamily = fonts.regular,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontFeatureSettings = TABULAR,
    ),
    mono = TextStyle(
        fontFamily = fonts.medium,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontFeatureSettings = TABULAR,
    ),
    code = TextStyle(
        fontFamily = fonts.displaySemiBold,
        fontWeight = FontWeight.SemiBold,
        fontSize = 44.sp,
        lineHeight = 52.sp,
        letterSpacing = (-0.01).em,
        fontFeatureSettings = "tnum, zero",
    ),
    fonts = fonts,
)

/**
 * The same scale for the app in Persian. Persian letters are smaller in their em and carry dots and
 * tails above and below the line, so sizes go up a little and lines open up; joined letters take no
 * tight tracking; and figures are proportional, as equal-width cells leave holes around ۱ and ٫.
 * Lines are kept at full height and centred, so one line sits in the middle of its button or row.
 * One-time codes and [EssageTypography.mono] stay as they are: their digits are Inter's.
 */
fun persianTypography(fonts: EssageFonts): EssageTypography {
    val base = essageTypography(fonts)
    fun TextStyle.persian(size: Double, line: Int) = copy(
        fontSize = size.sp,
        lineHeight = line.sp,
        letterSpacing = 0.sp,
        fontFeatureSettings = null,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )
    return base.copy(
        display = base.display.persian(38.0, 50),
        headline = base.headline.persian(28.0, 40),
        title = base.title.persian(20.0, 30),
        body = base.body.persian(16.5, 26),
        bodyStrong = base.bodyStrong.persian(16.5, 25),
        bodySmall = base.bodySmall.persian(15.5, 24),
        label = base.label.persian(13.5, 20),
        detail = base.detail.persian(13.5, 20),
        caption = base.caption.persian(12.5, 18),
    )
}

val DefaultEssageTypography = essageTypography(EssageFonts.Default)

/** Same faces on every Material slot, so stock M3 components don't fall back to Roboto. */
internal fun EssageTypography.toMaterialTypography(): Typography {
    val base = Typography()
    fun TextStyle.with(weight: FontWeight) = copy(fontFamily = fonts.text(weight), fontWeight = weight)
    return Typography(
        displayLarge = display,
        displayMedium = base.displayMedium.copy(fontFamily = fonts.displayBold, fontWeight = FontWeight.Bold),
        displaySmall = base.displaySmall.copy(fontFamily = fonts.displayBold, fontWeight = FontWeight.Bold),
        headlineLarge = headline,
        headlineMedium = base.headlineMedium.copy(fontFamily = fonts.displayBold, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = fonts.displaySemiBold, fontWeight = FontWeight.SemiBold),
        titleLarge = title,
        titleMedium = base.titleMedium.with(FontWeight.SemiBold),
        titleSmall = base.titleSmall.with(FontWeight.Medium),
        bodyLarge = body,
        bodyMedium = base.bodyMedium.with(FontWeight.Normal),
        bodySmall = base.bodySmall.with(FontWeight.Normal),
        labelLarge = label,
        labelMedium = base.labelMedium.with(FontWeight.Medium),
        labelSmall = base.labelSmall.with(FontWeight.Medium),
    )
}
