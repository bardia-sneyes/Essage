package com.essage.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import com.essage.app.essageApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * SMS_DELIVER: only the default SMS app gets this, and it is responsible for storing the text.
 * Storing, OTP detection and notifying happen off the main thread inside goAsync(), with the
 * process lifted to foreground priority meanwhile ([IncomingBoost]).
 */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SMS_DELIVER) return
        val app = context.essageApp
        val start = SystemClock.uptimeMillis()
        // First, while the broadcast still allows starting a foreground service.
        IncomingBoost.hold(app)
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                // Blocked senders are dropped before anything is stored, like the system does.
                if (isBlocked { app.data.blocking.shouldDropSms(intent) }) {
                    Log.i(TAG, "Dropped SMS from a blocked sender")
                    return@launch
                }
                val sms = app.telephony.incoming.process(intent) ?: return@launch
                app.incomingHandler.handle(sms)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle incoming SMS", e)
            } finally {
                Log.i(TAG, "Text handled in ${SystemClock.uptimeMillis() - start} ms")
                pending.finish()
                IncomingBoost.release()
            }
        }
    }

    private companion object {
        const val ACTION_SMS_DELIVER = "android.provider.Telephony.SMS_DELIVER"
        const val TAG = "SmsDeliver"
    }
}
