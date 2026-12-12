package com.essage.app.receiver

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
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
import org.robolectric.shadows.ShadowSettings
import java.time.Duration

/** Foreground priority lasts exactly as long as someone holds it, and never past its cap. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class IncomingBoostTest {
    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ShadowSettings.setCanDrawOverlays(true)
    }

    @After
    fun tearDown() {
        // Drain holds left by a failed test.
        IncomingBoost.releaseAllForTest()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun startedService() = shadowOf(app).nextStartedService

    @Test
    fun startsOnceForSeveralHoldsAndStopsWithTheLast() {
        val first = IncomingBoost.hold(app)
        val second = IncomingBoost.hold(app)
        assertNotNull(first)
        assertNotNull(second)
        assertEquals(IncomingBoostService::class.java.name, startedService()?.component?.className)
        assertNull("one service for both holds", startedService())

        val controller = Robolectric.buildService(IncomingBoostService::class.java).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        assertNotNull("foreground, with its notification", service.lastForegroundNotification)

        IncomingBoost.release(first)
        idle()
        assertFalse(service.isStoppedBySelf)
        assertTrue(IncomingBoost.active)

        IncomingBoost.release(second)
        idle()
        assertTrue(service.isStoppedBySelf)
        assertTrue(service.isForegroundStopped)
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun aTokenReleasedTwiceDoesNotReleaseSomeoneElsesHold() {
        val receiver = IncomingBoost.hold(app)
        val popup = IncomingBoost.hold(app)
        IncomingBoost.release(receiver)
        IncomingBoost.release(receiver)
        idle()
        assertTrue("the popup's hold survives", IncomingBoost.active)
        IncomingBoost.release(popup)
        idle()
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun noPopupMeansNoService() {
        ShadowSettings.setCanDrawOverlays(false)
        assertNull(IncomingBoost.hold(app))
        assertNull("no foreground service for an ordinary text", startedService())
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun popupsSwitchedOffMeanNoService() {
        val settings = (app as com.essage.app.EssageApp).settings
        val before = settings.current
        settings.update { it.copy(otpOverlay = false) }
        try {
            assertNull(IncomingBoost.hold(app))
            assertNull("no bank", IncomingBoost.hold(app) { "Northwind" })
            assertNull(startedService())
            // Bank cards have their own switch.
            assertNotNull(IncomingBoost.hold(app) { "Bank Mellat" })
            settings.update { it.copy(bankCards = false) }
            assertNull(IncomingBoost.hold(app) { "Bank Mellat" })
        } finally {
            settings.update { before }
        }
    }

    @Test
    fun aServiceThatStartsAfterTheLastReleaseStopsAtOnce() {
        IncomingBoost.release(IncomingBoost.hold(app))
        idle()

        val controller = Robolectric.buildService(IncomingBoostService::class.java).create().startCommand(0, 1)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun aForgottenHoldEndsAfterTheCap() {
        val forgotten = IncomingBoost.hold(app)
        val controller = Robolectric.buildService(IncomingBoostService::class.java).create().startCommand(0, 1)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(151))
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertFalse(IncomingBoost.active)
        // A late release of the forgotten hold changes nothing.
        IncomingBoost.release(forgotten)
        idle()
        assertFalse(IncomingBoost.active)
    }

    @Test
    @Config(sdk = [33])
    fun olderAndroidRunsWithoutIt() {
        assertNull(IncomingBoost.hold(app))
        assertNull(startedService())
        assertFalse(IncomingBoost.active)
    }
}
