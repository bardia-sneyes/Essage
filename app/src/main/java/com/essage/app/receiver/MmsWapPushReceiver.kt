package com.essage.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * WAP_PUSH_DELIVER for MMS. Required for the default SMS role; downloading and storing MMS
 * arrives in M3, so for now the notification indication is only logged.
 */
class MmsWapPushReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("MmsWapPush", "MMS indication received (${intent.type}); MMS support lands in M3")
    }
}
