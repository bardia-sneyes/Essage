package com.essage.app.agents

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.essage.app.essageApp

/**
 * Keeps the Claude Code event streams open while Essage is in the background, when the user
 * turned on Settings > Agents > Stay connected. Shows a quiet ongoing notification, as Android
 * requires. Started while the app is on screen (a background start is not allowed).
 */
class AgentLinkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = essageApp
        val count = intent?.getIntExtra(EXTRA_COUNT, 1) ?: 1
        try {
            ServiceCompat.startForeground(
                this,
                AgentNotifier.LINK_NOTIFICATION_ID,
                app.agentNotifier.linkNotification(count),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
                } else {
                    0
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not stay connected in the background", e)
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        app.syncAgentListening()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        essageApp.syncAgentListening()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AgentLink"
        private const val EXTRA_COUNT = "count"

        @Volatile
        var running = false
            private set

        fun start(context: Context, count: Int) {
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, AgentLinkService::class.java).putExtra(EXTRA_COUNT, count),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Background connection not started", e)
            }
        }

        fun stop(context: Context) {
            if (!running) return
            context.stopService(Intent(context, AgentLinkService::class.java))
        }
    }
}
