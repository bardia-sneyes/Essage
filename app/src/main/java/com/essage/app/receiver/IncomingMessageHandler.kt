package com.essage.app.receiver

import kotlinx.coroutines.launch
import com.essage.app.widget.EssageWidget
import android.provider.Settings
import android.util.Log
import com.essage.app.ActiveConversation
import com.essage.app.EssageApp
import com.essage.app.otp.OtpOverlay
import com.essage.app.util.copySensitive
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.WaitingMms
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What happens after a text is stored: OTP popup, code notification or message notification.
 *
 * Muted threads: no message notification at all. A one-time code is still surfaced (it is
 * time-critical and the user asked for it): the popup shows as usual and the code notification
 * is posted silently.
 *
 * Spam (by the rules or the user's spam lists): no notification and no popup, unless
 * "Notify for spam" is on; then it is an ordinary message notification.
 *
 * "Hide each message" (Settings > Spam filters): a text with a filtered word or phrase is hidden
 * from its conversation, so it never notifies (whatever "Notify for spam" says) and is marked read
 * at once, leaving no unread badge behind.
 */
class IncomingMessageHandler(private val app: EssageApp) {

    suspend fun handle(sms: IncomingSms) {
        // The widget shows the new thread (or code) whatever happens below.
        app.appScope.launch { EssageWidget.refresh(app) }
        val sender = try {
            app.telephony.repository.recipient(sms.address)
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            Recipient(sms.address, displayName = null, photoUri = null)
        }
        if (hides(sms.body, sms.address, sms.dateMillis, sender)) {
            markRead(sms.messageId, sms.isMms)
            return
        }
        // Spam (the rules or the user's spam lists) arrives silently unless the user asked otherwise.
        // A real one-time code is never spam unless its sender is on the spam numbers list.
        val spam = isSpam(sms.body, sms.address, sms.dateMillis, sender)
        if (spam && !app.settings.current.notifySpam) return
        val code = if (spam) null else detectCode(sms)
        val onScreen = ActiveConversation.isShowing(sms.threadId)
        val muted = isMuted(sms)

        if (code == null) {
            if (!onScreen && !muted) app.notifier.showMessage(sms, sender, groupName(sms.threadId))
            return
        }

        val settings = app.settings.current
        withContext(Dispatchers.Main) {
            if (settings.otpAutoCopy) copySensitive(app, code.code)
            settings.otpOverlay &&
                Settings.canDrawOverlays(app) &&
                OtpOverlay.show(
                    app, sender.label, code.code,
                    alreadyCopied = settings.otpAutoCopy,
                    address = sms.address,
                    body = sms.body,
                )
        }
        if (!onScreen) {
            app.notifier.showCode(
                sms = sms,
                sender = sender,
                code = code.code,
                // Alerts even with the popup up: banking and payment apps can make Android hide
                // every other app's popup without telling Essage, and the code is needed exactly
                // there. Notifications are never hidden that way.
                silent = muted,
                hideOnLockScreen = settings.otpHideOnLockScreen,
            )
        }
    }

    /**
     * An MMS that waits for a tap to download (auto-download off). Same rules as a text: spam
     * (judged on the sender and subject, the only things known yet) and muted threads stay quiet,
     * and nothing shows while the thread is on screen, where its Download button already is.
     */
    suspend fun handleWaitingMms(mms: WaitingMms) {
        val sender = try {
            app.telephony.repository.recipient(mms.address)
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            Recipient(mms.address, displayName = null, photoUri = null)
        }
        if (hides(mms.subject.orEmpty(), mms.address, mms.dateMillis, sender)) {
            markRead(mms.messageId, isMms = true)
            return
        }
        val spam = isSpam(mms.subject.orEmpty(), mms.address, mms.dateMillis, sender)
        if (spam && !app.settings.current.notifySpam) return
        if (ActiveConversation.isShowing(mms.threadId)) return
        if (isMuted(mms.threadId, mms.address)) return
        app.notifier.showWaitingMms(mms, sender)
    }

    private fun isMuted(sms: IncomingSms): Boolean = isMuted(sms.threadId, sms.address)

    private fun groupName(threadId: Long): String? = try {
        app.data.conversations.nameOf(threadId)
    } catch (e: Exception) {
        Log.w(TAG, "Name lookup failed", e)
        null
    }

    private fun isMuted(threadId: Long, address: String): Boolean = try {
        app.data.conversations.isMuted(threadId, address)
    } catch (e: Exception) {
        Log.w(TAG, "Mute check failed", e)
        false
    }

    private fun input(body: String, address: String, dateMillis: Long, sender: Recipient) = MessageInput(
        body = body,
        sender = address,
        senderIsContact = sender.displayName != null,
        timestampMillis = dateMillis,
    )

    /** "Hide each message" is on and [body] has a filtered word or phrase. */
    private fun hides(body: String, address: String, dateMillis: Long, sender: Recipient): Boolean = try {
        body.isNotBlank() && app.data.spam.filter().hides(input(body, address, dateMillis, sender))
    } catch (e: Exception) {
        Log.w(TAG, "Spam check failed", e)
        false
    }

    private suspend fun markRead(id: Long, isMms: Boolean) {
        try {
            app.telephony.repository.markMessageRead(id, isMms)
        } catch (e: Exception) {
            Log.w(TAG, "Could not mark a hidden message read", e)
        }
    }

    private fun isSpam(body: String, address: String, dateMillis: Long, sender: Recipient): Boolean = try {
        Intelligence.categorize(input(body, address, dateMillis, sender)).category == MessageCategory.Spam
    } catch (e: Exception) {
        Log.w(TAG, "Spam check failed", e)
        false
    }

    private fun detectCode(sms: IncomingSms): OtpMatch? = try {
        val rule = app.data.otpRules.current().ruleFor(sms.address)
        OtpDetector.detect(sms.body, sms.address, rule)?.takeIf { it.confidence >= OtpDetector.POPUP_THRESHOLD }
    } catch (e: Exception) {
        Log.w(TAG, "OTP detection failed", e)
        null
    }

    private companion object {
        const val TAG = "IncomingMessage"
    }
}
