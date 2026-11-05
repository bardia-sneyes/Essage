package com.essage.app.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import com.essage.app.EssageApp
import com.essage.app.R
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The code notification is laid out like the popup, and keeps the code off a private lock screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CodeNotificationTest {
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
    private val sender = Recipient("MyBank", null, null)

    @Before
    fun setUp() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun post(hideOnLockScreen: Boolean): Notification {
        app.notifier.showCode(sms, sender, "482913", silent = false, hideOnLockScreen = hideOnLockScreen)
        return shadowOf(manager).allNotifications.single()
    }

    private fun texts(views: RemoteViews?): Map<Int, String> {
        assertNotNull(views)
        val root = views!!.apply(app, FrameLayout(app))
        return listOf(R.id.notif_code, R.id.notif_sender, R.id.notif_caption).mapNotNull { id ->
            root.findViewById<TextView>(id)?.takeIf { it.visibility == View.VISIBLE }?.let { id to it.text.toString() }
        }.toMap()
    }

    @Test
    fun showsTheCodeAndSenderLikeThePopup() {
        val notification = post(hideOnLockScreen = false)
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        val folded = texts(notification.contentView)
        assertEquals("482913", folded[R.id.notif_code])
        assertEquals("MyBank", folded[R.id.notif_sender])
        val open = texts(notification.bigContentView)
        assertEquals("482913", open[R.id.notif_code])
        assertEquals(app.getString(R.string.inbox_otp_verification_code), open[R.id.notif_caption])
        assertNotNull(notification.headsUpContentView)
    }

    @Test
    fun aPrivateLockScreenShowsTheCardWithTheCodeMasked() {
        val notification = post(hideOnLockScreen = true)
        assertEquals(Notification.VISIBILITY_PRIVATE, notification.visibility)
        val public = notification.publicVersion
        assertNotNull(public)
        val open = texts(public.bigContentView)
        assertEquals("••••••", open[R.id.notif_code])
        assertEquals("MyBank", open[R.id.notif_sender])
        assertEquals(app.getString(R.string.inbox_notif_unlock_to_see), open[R.id.notif_caption])
        assertNull("no actions before unlocking", public.actions)
    }
}
