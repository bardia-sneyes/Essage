package com.essage.app.settings

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.essage.app.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With no language picked in Essage, the phone's decides: Persian on a Persian phone, English on any other. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AppLanguageFollowsPhoneTest {

    private fun title(): String = ApplicationProvider.getApplicationContext<Application>().getString(R.string.setup_next)

    @Test
    @Config(qualifiers = "fa")
    fun `a Persian phone gets Persian`() = assertEquals("بعدی", title())

    @Test
    @Config(qualifiers = "en")
    fun `an English phone gets English`() = assertEquals("Next", title())

    @Test
    @Config(qualifiers = "de")
    fun `any other language gets English`() = assertEquals("Next", title())

    @Test
    fun `nothing is picked in Essage by default`() = assertEquals(null, AppLanguage.System.tag)
}
