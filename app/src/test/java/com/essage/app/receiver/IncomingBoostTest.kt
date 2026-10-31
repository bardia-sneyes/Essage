package com.essage.app.receiver

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.Duration

/** Foreground priority lasts exactly as long as someone holds it, and never past its cap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class IncomingBoostTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        // Drain holds left by a failed test.
        repeat(4) { IncomingBoost.release() }
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun startedService() = shadowOf(app).nextStartedService

    @Test
    fun startsOnceForSeveralHoldsAndStopsWithTheLast() {
        IncomingBoost.hold(app)
        IncomingBoost.hold(app)
        assertEquals(IncomingBoostService::class.java.name, startedService()?.component?.className)
        assertNull("one service for both holds", startedService())

        val controller = Robolectric.buildService(IncomingBoostService::class.java).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        assertNotNull("foreground, with its notification", service.lastForegroundNotification)

        IncomingBoost.release()
        idle()
        assertFalse(service.isStoppedBySelf)
        assertTrue(IncomingBoost.active)

        IncomingBoost.release()
        idle()
        assertTrue(service.isStoppedBySelf)
        assertTrue(service.isForegroundStopped)
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun aServiceThatStartsAfterTheLastReleaseStopsAtOnce() {
        IncomingBoost.hold(app)
        IncomingBoost.release()
        idle()

        val controller = Robolectric.buildService(IncomingBoostService::class.java).create().startCommand(0, 1)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun aForgottenHoldEndsAfterTheCap() {
        IncomingBoost.hold(app)
        val controller = Robolectric.buildService(IncomingBoostService::class.java).create().startCommand(0, 1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertFalse(IncomingBoost.active)
    }

    @Test
    @Config(sdk = [33])
    fun olderAndroidRunsWithoutIt() {
        IncomingBoost.hold(app)
        assertNull(startedService())
        assertFalse(IncomingBoost.active)
    }
}
