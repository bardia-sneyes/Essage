package com.essage.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.essage.app.essageApp
import kotlinx.coroutines.launch

/**
 * Timers the widget needs to outlive the app process: a redraw when its code goes stale, and the
 * clipboard wipe after Copy. A main-thread handler dies with the process, an alarm does not.
 * Inexact alarms, so no permission is needed.
 */
object WidgetAlarms {
    private const val TAG = "WidgetAlarms"
    internal const val ACTION_CODE_EXPIRED = "com.essage.action.WIDGET_CODE_EXPIRED"
    internal const val ACTION_WIPE_CLIPBOARD = "com.essage.action.WIDGET_WIPE_CLIPBOARD"
    private const val EXTRA_CODE_HASH = "com.essage.extra.CODE_HASH"

    /**
     * The hash of the code whose in-process wipe ([com.essage.app.util.ClipboardClearer]) was armed
     * by this process. If it is still set when the alarm fires, the process never died, so that
     * wipe already ran and knew whether the user had copied something else since: the alarm
     * stands down. In the background the clipboard cannot be read, so it would wipe blindly.
     */
    @Volatile
    private var armedInProcess: Int? = null

    /** The wipe runs just after the in-process one, which then has already done (or skipped) it. */
    private const val WIPE_SLACK_MILLIS = 2_000L

    /** When the widget must be redrawn so [code] is gone: the first moment it is no longer fresh. */
    fun codeExpiresAt(code: WidgetModel.Code): Long = code.dateMillis + WidgetModel.CODE_FRESH_MILLIS + 1

    /** Redraws the widget once [code] expires; with no code, drops any earlier alarm. */
    fun scheduleCodeExpiry(context: Context, code: WidgetModel.Code?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pending(context, ACTION_CODE_EXPIRED, REQUEST_EXPIRY)
        if (code == null) alarms.cancel(intent) else alarms.set(AlarmManager.RTC, codeExpiresAt(code), intent)
    }

    /** Wipes the clipboard [delayMillis] from now if it still holds [code]; 0 means never. */
    fun scheduleClipboardWipe(context: Context, code: String, delayMillis: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pending(context, ACTION_WIPE_CLIPBOARD, REQUEST_WIPE) { putExtra(EXTRA_CODE_HASH, code.hashCode()) }
        if (delayMillis <= 0L) {
            armedInProcess = null
            alarms.cancel(intent)
        } else {
            armedInProcess = code.hashCode()
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + delayMillis + WIPE_SLACK_MILLIS, intent)
        }
    }

    /**
     * Whether to wipe. [currentText] is the clipboard's text, or null when Android 10+ hides it
     * from an app that is not in front: it cannot be checked then, and nothing says it changed.
     * Only the code's hash travels in the alarm, not the code.
     */
    internal fun shouldWipe(currentText: String?, codeHash: Int): Boolean =
        currentText == null || currentText.hashCode() == codeHash

    internal fun wipeClipboard(context: Context, codeHash: Int) {
        if (armedInProcess == codeHash) {
            armedInProcess = null
            return
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        val text = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        } catch (e: SecurityException) {
            null
        }
        if (!shouldWipe(text, codeHash)) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not clear the clipboard", e)
        }
    }

    internal fun codeHash(intent: Intent): Int = intent.getIntExtra(EXTRA_CODE_HASH, 0)

    private const val REQUEST_EXPIRY = 1
    private const val REQUEST_WIPE = 2

    private fun pending(context: Context, action: String, request: Int, extras: Intent.() -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            request,
            Intent(context, WidgetAlarmReceiver::class.java).setAction(action).apply(extras),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}

/** The alarms of [WidgetAlarms]. Not exported: only Essage's own alarms reach it. */
class WidgetAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetAlarms.ACTION_CODE_EXPIRED -> {
                val app = context.essageApp
                val pending = goAsync()
                app.appScope.launch {
                    try {
                        EssageWidget.refresh(app)
                    } finally {
                        pending.finish()
                    }
                }
            }
            WidgetAlarms.ACTION_WIPE_CLIPBOARD -> WidgetAlarms.wipeClipboard(context, WidgetAlarms.codeHash(intent))
        }
    }
}
