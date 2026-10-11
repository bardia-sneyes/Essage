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
 * message comes back through Telephony.incomingListener (see EssageApp).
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
                app.telephony.incomingMms.process(intent)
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
