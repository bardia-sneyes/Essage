package com.essage.app

import android.content.Context
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import java.security.KeyStore

/**
 * Essage used to chat with the user's own AI agents. That feature is gone; this removes what it
 * left behind on a phone that had it: its database (agents, chats and the SSH key), the Keystore
 * key that sealed their tokens, its notification channels and its one setting. Each step does
 * nothing when there is nothing to remove.
 */
internal object RemovedAgentData {
    private const val DATABASE = "agents.db"
    private const val KEY_ALIAS = "essage-agent-tokens"
    private val CHANNELS = listOf("agents", "agents_link")
    private const val SETTING = "agents_in_background"

    fun clear(context: Context) {
        try {
            if (context.getDatabasePath(DATABASE).exists()) context.deleteDatabase(DATABASE)
            val notifications = NotificationManagerCompat.from(context)
            CHANNELS.forEach { id -> if (notifications.getNotificationChannelCompat(id) != null) notifications.deleteNotificationChannel(id) }
            val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            if (settings.contains(SETTING)) settings.edit().remove(SETTING).apply()
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keys.containsAlias(KEY_ALIAS)) keys.deleteEntry(KEY_ALIAS)
        } catch (e: Exception) {
            Log.w("RemovedAgentData", "Couldn't clear old agent data", e)
        }
    }
}
