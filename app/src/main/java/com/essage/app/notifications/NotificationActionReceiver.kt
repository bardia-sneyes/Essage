package com.essage.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.util.copySensitive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Copy, Mark read and Download buttons on notifications. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.essageApp
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L)
        val tag = intent.getStringExtra(Notifier.EXTRA_TAG)
        val id = intent.getIntExtra(Notifier.EXTRA_ID, 0)

        when (intent.action) {
            ACTION_COPY_CODE -> {
                val code = intent.getStringExtra(Notifier.EXTRA_CODE) ?: return
                copySensitive(context, code)
                Toast.makeText(context, context.getString(R.string.inbox_code_copied), Toast.LENGTH_SHORT).show()
                if (tag != null) app.notifier.cancel(tag, id)
                markRead(app, threadId)
            }
            ACTION_MARK_READ -> {
                if (tag != null) app.notifier.cancel(tag, id)
                markRead(app, threadId)
            }
            ACTION_DOWNLOAD_MMS -> {
                val messageId = intent.getLongExtra(Notifier.EXTRA_MESSAGE_ID, -1L)
                // The notification stays until the result is known: a failure must leave a way to retry.
                if (messageId >= 0) download(app, messageId, threadId, tag, id)
            }
        }
    }

    /**
     * Starts fetching a waiting MMS; when it lands it notifies like any new message and the
     * waiting notification goes ([PendingMmsDownloads.landed]). A failure is reported by the
     * "waiting" notification coming back; one that cannot even start is reported here.
     */
    private fun download(app: com.essage.app.EssageApp, messageId: Long, threadId: Long, tag: String?, id: Int) {
        Toast.makeText(app, app.getString(R.string.inbox_notif_downloading_picture), Toast.LENGTH_SHORT).show()
        if (tag != null) PendingMmsDownloads.request(messageId, threadId, tag, id)
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                app.telephony.mms.download(messageId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("NotificationAction", "MMS download failed", e)
                PendingMmsDownloads.failed(messageId)
                PendingMmsDownloads.showRetryMessage(app)
            } finally {
                pending.finish()
            }
        }
    }

    private fun markRead(app: com.essage.app.EssageApp, threadId: Long) {
        if (threadId < 0) return
        val pending = goAsync()
        app.appScope.launch {
            try {
                app.telephony.repository.markThreadRead(threadId)
            } catch (e: Exception) {
                Log.w("NotificationAction", "Mark read failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_COPY_CODE = "com.essage.action.COPY_CODE"
        const val ACTION_MARK_READ = "com.essage.action.MARK_READ"
        const val ACTION_DOWNLOAD_MMS = "com.essage.action.DOWNLOAD_MMS"
    }
}
