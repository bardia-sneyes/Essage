package com.essage.app.receiver

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.essage.app.EssageApp
import com.essage.app.notifications.Notifier
import com.essage.core.telephony.IncomingSms
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A Class 0 text drops down in full, and is the only thing that happens for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FlashSmsTest {
    private val app: EssageApp get() = ApplicationProvider.getApplicationContext()
    private val manager get() = app.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun aFlashTextWithACodeStillShowsAsAFlashNotification() {
        val sms = IncomingSms(
            messageId = 77, threadId = 3, address = "+15550100",
            body = "Your code is 482913", dateMillis = 1_700_000_000_000, subscriptionId = 1, isFlash = true,
        )
        runBlocking { app.incomingHandler.handle(sms) }
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals(Notifier.CHANNEL_FLASH, shown.channelId)
        assertEquals("Your code is 482913", shown.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
    }

    @Test
    fun aFlashTextThatIsSpamStaysSilent() {
        runBlocking { app.data.spam.addWord("lottery winner") }
        val sms = IncomingSms(
            messageId = 78, threadId = 4, address = "+15550199",
            body = "You are our lottery winner, call now", dateMillis = 1_700_000_000_000, subscriptionId = 1,
            isFlash = true,
        )
        runBlocking { app.incomingHandler.handle(sms) }
        assertTrue(shadowOf(manager).allNotifications.isEmpty())
    }
}
