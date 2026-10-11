package com.essage.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.essage.app.essageApp
import com.essage.app.util.copySensitive
import kotlinx.coroutines.launch

/** Copy and Mark read buttons on notifications. */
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
                Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                if (tag != null) app.notifier.cancel(tag, id)
                markRead(app, threadId)
            }
            ACTION_MARK_READ -> {
                if (tag != null) app.notifier.cancel(tag, id)
                markRead(app, threadId)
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
    }
}
