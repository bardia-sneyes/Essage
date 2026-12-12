package com.essage.app.screenshots

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.essage.app.util.AppText
import com.essage.core.designsystem.component.LocalBackdropBlur
import com.essage.core.designsystem.theme.EssageTheme
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Base of the JVM screenshot tests: Robolectric Native Graphics renders the real composables
 * with fake data (see [Fakes]), Roborazzi writes them as PNGs. Every test runs in light and dark.
 *
 * Record: `./gradlew :app:recordRoborazziDebug` -> app/build/outputs/roborazzi/<name>-<theme>.png.
 * A plain `test` run still composes every screen (so a crash fails the build) but saves nothing
 * and compares nothing: there is no committed baseline.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = PIXEL, application = Application::class)
abstract class ScreenshotTest(protected val dark: Boolean) {
    @get:Rule
    val compose = createComposeRule()

    /** What another test installed may be in another language. */
    @Before
    fun installTexts() = AppText.install(RuntimeEnvironment.getApplication())

    private val themeName: String get() = if (dark) "dark" else "light"

    /**
     * Renders [content] full-screen in the Essage theme and saves it as `<name>-<theme>.png`.
     * [rtl] lays it out right-to-left in a Persian locale, as on a phone set to Persian (dates and
     * "Today" follow it); the test itself needs [PERSIAN] for the words. [fontScale] mimics the system font size setting.
     * [screen] captures every window (dialogs included) instead of only the activity's.
     */
    @OptIn(ExperimentalRoborazziApi::class)
    protected fun snap(
        name: String,
        rtl: Boolean = false,
        fontScale: Float = 1f,
        /** Essage's own text size setting, multiplied onto [fontScale]. */
        textScale: Float = 1f,
        screen: Boolean = false,
        /** Drive the clock by hand for this long instead of running until idle (timed content). */
        advanceMillis: Long? = null,
        content: @Composable () -> Unit,
    ) {
        if (advanceMillis != null) compose.mainClock.autoAdvance = false
        val previousLocale = Locale.getDefault()
        if (rtl) Locale.setDefault(Locale.forLanguageTag("fa-IR"))
        try {
            render(name, rtl, fontScale, textScale, screen, advanceMillis, content)
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    private fun render(
        name: String,
        rtl: Boolean,
        fontScale: Float,
        textScale: Float,
        screen: Boolean,
        advanceMillis: Long?,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                LocalDensity provides Density(density.density, fontScale),
                // Coil hands AsyncImage the generated test pictures synchronously in inspection mode.
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides previewImages,
                // Robolectric draws layers but not blur effects: show the glass fallback instead.
                LocalBackdropBlur provides false,
            ) {
                EssageTheme(darkTheme = dark, textScale = textScale) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(EssageTheme.colors.background),
                    ) {
                        content()
                    }
                }
            }
        }
        if (advanceMillis != null) compose.mainClock.advanceTimeBy(advanceMillis) else compose.waitForIdle()
        if (screen) captureScreenRoboImage(path(name)) else compose.onRoot().captureRoboImage(path(name))
    }

    protected fun path(name: String): String = "$OUTPUT_DIR/$name-$themeName.png"

    companion object {
        const val OUTPUT_DIR = "build/outputs/roborazzi"

        private val previewImages = AsyncImagePreviewHandler { request ->
            val seed = when (request.data.toString()) {
                Fakes.IMAGE_URI_2 -> 1
                Fakes.IMAGE_URI_3 -> 2
                else -> 0
            }
            Fakes.picture(seed).asImage()
        }

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes(): List<Array<Any>> = listOf(arrayOf<Any>(false), arrayOf<Any>(true))
    }
}

/** A Pixel 7-sized phone: 412 x 915 dp at xxhdpi. */
const val PIXEL = "w412dp-h915dp-xxhdpi"

/** Same width, tall enough to show a whole scrolling screen in one picture. */
const val TALL = "w412dp-h2400dp-xxhdpi"

/** [PIXEL] with the app in Persian. */
const val PERSIAN = "fa-ldrtl-$PIXEL"
