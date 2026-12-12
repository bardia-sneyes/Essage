package com.essage.app.otp

import androidx.test.core.app.ApplicationProvider
import com.essage.app.EssageApp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PopupLogTest {
    private val app: EssageApp get() = ApplicationProvider.getApplicationContext()

    private fun waitFor(condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(20)
        }
        return condition()
    }

    @Test
    fun keepsLinesWhilePopupsAreOn() {
        PopupLog.add(app, "kept-line-on")
        assertTrue(waitFor { PopupLog.text(app).contains("kept-line-on") })
        // Batched: reaches the file a moment later.
        assertTrue(waitFor { java.io.File(app.filesDir, "popup-log.txt").takeIf { it.exists() }?.readText()?.contains("kept-line-on") == true })
    }

    @Test
    fun writesNothingWhilePopupsAreOff() {
        app.settings.update { it.copy(otpOverlay = false, bankCards = false) }
        try {
            PopupLog.add(app, "dropped-line-off")
            Thread.sleep(300)
            assertFalse(PopupLog.text(app).contains("dropped-line-off"))
        } finally {
            app.settings.update { it.copy(otpOverlay = true, bankCards = true) }
        }
    }
}
