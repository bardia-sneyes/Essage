package com.essage.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import com.essage.app.notifications.ConversationIds
import com.essage.app.notifications.Notifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LaunchRequestIntentTest {
    private fun from(intent: Intent) = LaunchRequest.from(intent, "com.essage") { "image/png" }

    @Test
    fun notificationAndWidgetTapsOpenTheThread() {
        val intent = Intent(Notifier.ACTION_OPEN_THREAD).putExtra(Notifier.EXTRA_THREAD_ID, 7L)
        assertEquals(LaunchRequest.OpenThread(7L), from(intent))
    }

    @Test
    fun conversationShortcutsOpenTheThread() {
        val intent = Intent(Intent.ACTION_VIEW).putExtra(Notifier.EXTRA_THREAD_ID, 7L)
        assertEquals(LaunchRequest.OpenThread(7L), from(intent))
    }

    @Test
    fun theThreadExtraAloneOpensNothing() {
        assertNull(from(Intent().putExtra(Notifier.EXTRA_THREAD_ID, 7L)))
        assertNull(from(Intent(Intent.ACTION_MAIN).putExtra(Notifier.EXTRA_THREAD_ID, 7L)))
        assertNull(from(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Notifier.EXTRA_THREAD_ID, 7L)))
    }

    @Test
    fun smsLinkIgnoresTheThreadExtra() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("sms:+15550100")).putExtra(Notifier.EXTRA_THREAD_ID, 7L)
        assertEquals(LaunchRequest.Compose(listOf("+15550100"), null), from(intent))
    }

    @Test
    fun plainShareStaysACompose() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "hi")
        assertEquals(LaunchRequest.Compose(emptyList(), "hi"), from(intent))
    }

    @Test
    fun directShareOpensThatConversationWithTheText() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "hi")
            .putExtra(Intent.EXTRA_SHORTCUT_ID, ConversationIds.shortcutId(42L))
        assertEquals(LaunchRequest.ShareToThread(42L, "hi"), from(intent))
    }

    @Test
    fun aBankCardOpensItsPaymentOrFailingThatFinancials() {
        val intent = Intent(LaunchRequest.ACTION_MONEY_EDIT)
        assertEquals(LaunchRequest.Financials, from(intent))
        assertEquals(LaunchRequest.MoneyEdit("k"), from(intent.putExtra(LaunchRequest.EXTRA_MOVEMENT, "k")))
    }

    @Test
    fun directShareWithAForeignShortcutIdIsAnOrdinaryShare() {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "hi")
            .putExtra(Intent.EXTRA_SHORTCUT_ID, "somebody_else")
        assertEquals(LaunchRequest.Compose(emptyList(), "hi"), from(intent))
    }

    @Test
    fun directShareKeepsOnlyOtherAppsContentUris() {
        val intent = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://media/external/images/1"))
            .putExtra(Intent.EXTRA_SHORTCUT_ID, ConversationIds.shortcutId(3L))
        val request = from(intent) as LaunchRequest.ShareToThread
        assertEquals(1, request.attachments.size)

        val own = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse("content://com.essage.files/x"))
            .putExtra(Intent.EXTRA_SHORTCUT_ID, ConversationIds.shortcutId(3L))
        // Nothing usable is left, so there is nothing to share.
        assertNull(from(own))
        assertTrue(request.threadId == 3L)
    }
}
