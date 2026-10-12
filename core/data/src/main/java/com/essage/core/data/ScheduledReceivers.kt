package com.essage.core.data

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.launch

/** The alarm of [AlarmScheduledMessages]: sends what is due and arms the next one. */
class ScheduledAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        rearmAsync(context)
    }

    internal companion object {
        const val ACTION = "com.essage.core.data.action.SCHEDULED_ALARM"
    }
}

/** Re-arms scheduled messages after reboot, app update or an exact-alarm permission change. */
class ScheduledRearmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            -> rearmAsync(context)
        }
    }
}

private fun BroadcastReceiver.rearmAsync(context: Context) {
    val pending = goAsync()
    val data = EssageData.create(context)
    data.scope.launch {
        try {
            data.scheduled.rearm()
        } catch (e: Exception) {
            Log.e(TAG, "Re-arming scheduled messages failed", e)
        } finally {
            pending.finish()
        }
    }
}
