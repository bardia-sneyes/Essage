package com.essage.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.essage.app.essageApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * WAP_PUSH_DELIVER for MMS: stores the notification and starts the download. The downloaded
 * message comes back through Telephony.incomingListener (see EssageApp). With auto-download off
 * the user gets a "Picture message from X" notification to download it from instead.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_WAP_PUSH_DELIVER) return
        val app = context.essageApp
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                // Blocked senders are dropped before anything is stored or downloaded.
                if (isBlocked { app.data.blocking.shouldDropMms(intent) }) {
                    Log.i(TAG, "Dropped MMS from a blocked sender")
                    return@launch
                }
                // With auto-download off the MMS waits on the carrier; offer it in a notification.
                val waiting = app.telephony.incomingMms.process(intent)
                if (waiting != null) app.incomingHandler.handleWaitingMms(waiting)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle MMS notification", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val ACTION_WAP_PUSH_DELIVER = "android.provider.Telephony.WAP_PUSH_DELIVER"
        const val TAG = "MmsWapPush"
    }
}
