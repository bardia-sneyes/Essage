package com.essage.app.receiver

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
 */
class IncomingMessageHandler(private val app: EssageApp) {

    suspend fun handle(sms: IncomingSms) {
        val sender = try {
            app.telephony.repository.recipient(sms.address)
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            Recipient(sms.address, displayName = null, photoUri = null)
        }
        // Spam (the rules or the user's spam lists) arrives silently unless the user asked otherwise.
        // A real one-time code is never spam unless its sender is on the spam numbers list.
        val spam = isSpam(sms, sender)
        if (spam && !app.settings.current.notifySpam) return
        val code = if (spam) null else detectCode(sms)
        val onScreen = ActiveConversation.isShowing(sms.threadId)
        val muted = isMuted(sms)

        if (code == null) {
            if (!onScreen && !muted) app.notifier.showMessage(sms, sender)
            return
        }

        val settings = app.settings.current
        val overlayShown = withContext(Dispatchers.Main) {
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
                silent = overlayShown || muted,
                hideOnLockScreen = settings.otpHideOnLockScreen,
            )
        }
    }

    private fun isMuted(sms: IncomingSms): Boolean = try {
        app.data.conversations.isMuted(sms.threadId, sms.address)
    } catch (e: Exception) {
        Log.w(TAG, "Mute check failed", e)
        false
    }

    private fun isSpam(sms: IncomingSms, sender: Recipient): Boolean = try {
        val input = MessageInput(
            body = sms.body,
            sender = sms.address,
            senderIsContact = sender.displayName != null,
            timestampMillis = sms.dateMillis,
        )
        Intelligence.categorize(input).category == MessageCategory.Spam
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
