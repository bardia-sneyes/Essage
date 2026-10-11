package com.essage.app.receiver

import android.provider.Settings
import android.util.Log
import com.essage.app.ActiveConversation
import com.essage.app.EssageApp
import com.essage.app.otp.OtpOverlay
import com.essage.app.util.copySensitive
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What happens after a text is stored: OTP popup, code notification or message notification. */
class IncomingMessageHandler(private val app: EssageApp) {

    suspend fun handle(sms: IncomingSms) {
        val sender = try {
            app.telephony.repository.recipient(sms.address)
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed", e)
            Recipient(sms.address, displayName = null, photoUri = null)
        }
        val code = detectCode(sms)
        val onScreen = ActiveConversation.isShowing(sms.threadId)

        if (code == null) {
            if (!onScreen) app.notifier.showMessage(sms, sender)
            return
        }

        val settings = app.settings.current
        val overlayShown = withContext(Dispatchers.Main) {
            if (settings.otpAutoCopy) copySensitive(app, code.code)
            settings.otpOverlay &&
                Settings.canDrawOverlays(app) &&
                OtpOverlay.show(app, sender.label, code.code, alreadyCopied = settings.otpAutoCopy)
        }
        if (!onScreen) {
            app.notifier.showCode(
                sms = sms,
                sender = sender,
                code = code.code,
                silent = overlayShown,
                hideOnLockScreen = settings.otpHideOnLockScreen,
            )
        }
    }

    private fun detectCode(sms: IncomingSms): OtpMatch? = try {
        OtpDetector.detect(sms.body, sms.address)?.takeIf { it.confidence >= OtpDetector.POPUP_THRESHOLD }
    } catch (e: Exception) {
        Log.w(TAG, "OTP detection failed", e)
        null
    }

    private companion object {
        const val TAG = "IncomingMessage"
    }
}
