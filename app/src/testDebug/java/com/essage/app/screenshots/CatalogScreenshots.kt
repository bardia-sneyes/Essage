package com.essage.app.screenshots

import com.essage.app.catalog.CatalogScreen
import com.essage.core.designsystem.theme.ThemeMode
import org.junit.Test
import org.robolectric.annotation.Config

/** The component catalog lives in the debug source set, so its screenshots do too. */
class CatalogScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    @Test
    fun catalog() = snap("catalog") {
        CatalogScreen(themeMode = ThemeMode.System, onThemeModeChange = {})
    }

    @Test
    @Config(qualifiers = "w412dp-h3200dp-xxhdpi")
    fun catalogAll() = snap("catalog-all") {
        CatalogScreen(themeMode = ThemeMode.System, onThemeModeChange = {})
    }
}
