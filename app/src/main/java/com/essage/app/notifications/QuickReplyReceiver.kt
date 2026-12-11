package com.essage.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.essage.app.conversation.SimChoice
import com.essage.app.essageApp
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
        // The intent is mutable, so only the thread id is read from it; who the thread is with, what
        // it is called and which SIM it came in on are looked up here.
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L)
        if (text.isNullOrEmpty() || threadId < 0) return

        val app = context.essageApp
        val pending = goAsync()
        // IO: the provider and the contacts database are blocking calls.
        app.appScope.launch(Dispatchers.IO) {
            try {
                val conversation = try {
                    app.telephony.repository.conversation(threadId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Could not look up the thread", e)
                    null
                }
                val address = conversation?.recipients?.firstOrNull()?.address ?: return@launch
                val label = app.data.conversations.nameOf(threadId) ?: conversation.title
                val failed = try {
                    // A group thread gets one MMS to everyone, like a reply from the conversation screen.
                    val group = conversation.takeIf { it.isGroup }?.recipients?.map { it.address }
                    // On a dual-SIM phone the reply leaves on the SIM the thread's latest text came in on.
                    val sims = app.telephony.sims
                    val incomingSim = try {
                        app.telephony.repository.messages(threadId).first().latestIncomingSim()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not read the thread's SIM", e)
                        -1
                    }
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
                app.notifier.showReply(threadId, address, label, text, failed, conversation.brand)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Whether the message [id] in [messages] was stored as failed. */
        internal fun isFailed(messages: List<Message>, id: Long, isMms: Boolean): Boolean =
            messages.any { it.id == id && it.isMms == isMms && it.status == MessageStatus.Failed }

        /** The SIM the newest incoming message of [this] arrived on, or -1 when unknown. */
        internal fun List<Message>.latestIncomingSim(): Int =
            lastOrNull { it.direction == Direction.Incoming && it.subscriptionId >= 0 }?.subscriptionId ?: -1

        const val ACTION_REPLY = "com.essage.action.QUICK_REPLY"
        const val KEY_REPLY = "reply_text"
        private const val TAG = "QuickReply"
    }
}
