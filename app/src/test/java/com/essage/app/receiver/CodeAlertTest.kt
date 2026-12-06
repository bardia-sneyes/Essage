package com.essage.app.receiver

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import com.essage.app.EssageApp
import com.essage.app.otp.OtpOverlay
import com.essage.core.telephony.IncomingSms
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowSettings
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference

/** A text with a code alerts once: the popup when the user can see it, otherwise the notification. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class CodeAlertTest {
    private val app: EssageApp get() = ApplicationProvider.getApplicationContext()
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    private val sms = IncomingSms(
        messageId = 41,
        threadId = 7,
        address = "MyBank",
        body = "Your MyBank code is 482913. Don't share it.",
        dateMillis = 1_700_000_000_000,
        subscriptionId = 1,
    )

    @Before
    fun setUp() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowSettings.setCanDrawOverlays(true)
        // Robolectric doesn't draw windows; on a phone a popup nothing hides draws at once.
        OtpOverlay.drawnForTest = true
    }

    @After
    fun tearDown() {
        OtpOverlay.dismiss()
        OtpOverlay.drawnForTest = null
        shadowOf(Looper.getMainLooper()).idle()
    }

    /** The handler hops to the main thread for the popup, so it runs elsewhere while this one loops. */
    private fun handle() {
        val done = AtomicReference<Result<Unit>?>(null)
        Thread { done.set(runCatching { runBlocking { app.incomingHandler.handle(sms) } }) }.start()
        val deadline = System.currentTimeMillis() + 20_000
        while (done.get() == null) {
            check(System.currentTimeMillis() < deadline) { "handler didn't finish" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        done.get()!!.getOrThrow()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun posted(): List<Notification> = shadowOf(manager).allNotifications

    private fun alerts(notification: Notification): Boolean =
        // NotificationCompat's setSilent: no sound, and the group alerts only through its summary.
        notification.group == null || notification.groupAlertBehavior != Notification.GROUP_ALERT_SUMMARY

    @Test
    fun withThePopupUpTheNotificationWaitsSilently() {
        handle()
        val codes = posted()
        assertEquals("one code notification, no message notification", 1, codes.size)
        assertTrue(codes.single().extras.getCharSequence(Notification.EXTRA_TITLE).toString().startsWith("482913"))
        assertFalse("the popup is the alert", alerts(codes.single()))
    }

    @Test
    fun onTheLockScreenTheNotificationAlerts() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        handle()
        assertTrue(alerts(posted().single()))
    }

    @Test
    fun withTheScreenOffTheNotificationAlerts() {
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(false)
        handle()
        assertTrue(alerts(posted().single()))
    }

    @Test
    fun withoutThePopupTheNotificationAlerts() {
        ShadowSettings.setCanDrawOverlays(false)
        handle()
        assertTrue(alerts(posted().single()))
    }

    @Test
    fun aPopupThatShowsStaysTheOnlyAlert() {
        handle()
        // Past the time a popup has to show: one that did is never followed by a second alert.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertFalse(alerts(posted().single()))
    }

    @Test
    fun aPopupAnotherAppHidesIsDroppedAndTheNotificationAlerts() {
        OtpOverlay.drawnForTest = false
        handle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertFalse("the late popup is gone", OtpOverlay.isShowing)
        assertTrue("the notification alerts instead", alerts(posted().single()))
    }

    @Test
    fun foregroundPriorityLastsAsLongAsThePopup() {
        // Robolectric's clock runs ahead with each frame (one idle is past the card's own 8s), so
        // check before any frames run.
        var gone = 0
        val boost = IncomingBoost.hold(app)
        assertNotNull(boost)
        assertTrue(OtpOverlay.show(app, "MyBank", "482913", onGone = { gone++; IncomingBoost.release(boost) }))
        assertTrue("the popup is up: still held", IncomingBoost.active)
        OtpOverlay.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("gone once", 1, gone)
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun aPopupWhoseFramesStopIsRemovedAnyway() {
        handle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61))
        assertFalse(OtpOverlay.isShowing)
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun foregroundPriorityEndsWhenAHiddenPopupIsDropped() {
        OtpOverlay.drawnForTest = false
        handle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertFalse(IncomingBoost.active)
    }
}
