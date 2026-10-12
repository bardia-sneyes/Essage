package com.essage.app.agents

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.essage.app.essageApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Reply, Mark read, Allow and Deny on agent notifications. */
class AgentActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.essageApp
        val agentId = intent.getLongExtra(AgentNotifier.EXTRA_AGENT_ID, -1L)
        if (agentId < 0) return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID)
        when (intent.action) {
            ACTION_REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString()?.trim()
                if (text.isNullOrEmpty()) return
                app.agents.send(agentId, text)
                runAsync(app) {
                    app.agentStore.markRead(agentId)
                    app.agentStore.agent(agentId)?.let { app.agentNotifier.showSent(it, text) }
                }
            }
            ACTION_READ -> runAsync(app) {
                app.agentStore.markRead(agentId)
                app.agentNotifier.cancelChat(agentId)
            }
            ACTION_ALLOW, ACTION_DENY -> {
                if (requestId == null) return
                app.agents.decide(agentId, requestId, allow = intent.action == ACTION_ALLOW)
                app.agentNotifier.cancelPermission(agentId, requestId)
            }
        }
    }

    private fun runAsync(app: com.essage.app.EssageApp, block: () -> Unit) {
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "com.essage.action.AGENT_REPLY"
        const val ACTION_READ = "com.essage.action.AGENT_READ"
        const val ACTION_ALLOW = "com.essage.action.AGENT_ALLOW"
        const val ACTION_DENY = "com.essage.action.AGENT_DENY"
        const val KEY_REPLY = "agent_reply_text"
        const val EXTRA_REQUEST_ID = "com.essage.extra.AGENT_REQUEST_ID"
        const val EXTRA_NOTIFICATION_ID = "com.essage.extra.AGENT_NOTIFICATION_ID"
    }
}
