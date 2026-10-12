package com.essage.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.essage.app.essageApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Sends the text typed into a notification's Reply field. */
class QuickReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REPLY) return
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_REPLY)
            ?.toString()
            ?.trim()
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L)
        val address = intent.getStringExtra(Notifier.EXTRA_ADDRESS)
        val label = intent.getStringExtra(Notifier.EXTRA_LABEL) ?: address
        if (text.isNullOrEmpty() || address == null || label == null || threadId < 0) return

        val app = context.essageApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                val failed = try {
                    // A group thread gets one MMS to everyone, like a reply from the conversation screen.
                    val group = app.telephony.repository.conversation(threadId)
                        ?.takeIf { it.isGroup }
                        ?.recipients?.map { it.address }
                    if (group != null) {
                        app.telephony.mms.send(group, text, emptyList())
                    } else {
                        app.telephony.sender.send(address, text)
                    }
                    app.telephony.repository.markThreadRead(threadId)
                    false
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Quick reply failed", e)
                    true
                }
                app.notifier.showReply(threadId, address, label, text, failed)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.essage.action.QUICK_REPLY"
        const val KEY_REPLY = "reply_text"
        private const val TAG = "QuickReply"
    }
}
