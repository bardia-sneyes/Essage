package com.essage.app.receiver

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.TelephonyManager
import android.util.Log
import com.essage.app.essageApp
import com.essage.app.util.SmsUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "Respond via message" from the incoming call screen: send without showing any UI. */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action != TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()
        val addresses = SmsUri.parse(intent.data?.encodedSchemeSpecificPart).addresses
        if (text.isNullOrEmpty() || addresses.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val app = essageApp
        app.appScope.launch {
            try {
                // One recipient that can't be sent to must not keep the text from the others.
                for (address in addresses) {
                    try {
                        app.telephony.sender.send(address, text)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e("HeadlessSend", "Respond via message failed", e)
                    }
                }
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
}
