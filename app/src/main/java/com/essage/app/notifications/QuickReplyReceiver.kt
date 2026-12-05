package com.essage.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.essage.app.conversation.SimChoice
import com.essage.app.essageApp
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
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
        val incomingSim = intent.getIntExtra(Notifier.EXTRA_SUBSCRIPTION_ID, -1)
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
                    // On a dual-SIM phone the reply leaves on the SIM the text came in on.
                    val sims = app.telephony.sims
                    val sim = SimChoice.pick(sims.active(), emptyList(), incomingSim, sims.defaultSmsSubscriptionId())
                    val id = if (group != null) {
                        app.telephony.mms.send(group, text, emptyList(), sim)
                    } else {
                        app.telephony.sender.send(address, text, sim)
                    }
                    // The senders record a failed hand-off (no SEND_SMS, radio refused) on the
                    // message and return normally, so look at what was stored.
                    val dispatchFailed = try {
                        isFailed(app.telephony.repository.messages(threadId).first(), id, group != null)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not check the sent reply", e)
                        false
                    }
                    if (!dispatchFailed) app.telephony.repository.markThreadRead(threadId)
                    dispatchFailed
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Quick reply failed", e)
                    true
                }
                app.notifier.showReply(threadId, address, label, text, failed, incomingSim)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Whether the message [id] in [messages] was stored as failed. */
        internal fun isFailed(messages: List<Message>, id: Long, isMms: Boolean): Boolean =
            messages.any { it.id == id && it.isMms == isMms && it.status == MessageStatus.Failed }

        const val ACTION_REPLY = "com.essage.action.QUICK_REPLY"
        const val KEY_REPLY = "reply_text"
        private const val TAG = "QuickReply"
    }
}
