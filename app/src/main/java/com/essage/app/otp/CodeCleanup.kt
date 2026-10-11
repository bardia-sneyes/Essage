package com.essage.app.otp

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.essage.app.EssageApp
import com.essage.app.essageApp
import com.essage.app.settings.CodeAutoDelete
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import kotlinx.coroutines.launch

/** Which stored messages "Auto-delete codes" removes. Pure. */
object CodeCleanupSelection {

    /**
     * The messages of [messages] to delete at [now]: received, older than [maxAgeMillis], and a
     * one-time code ([isCode]). Anything [isStarred] is kept (there is no starring yet; the
     * parameter is where it plugs in). A [maxAgeMillis] of 0 means the feature is off.
     */
    fun select(
        messages: List<Message>,
        now: Long,
        maxAgeMillis: Long,
        isCode: (Message) -> Boolean,
        isStarred: (Message) -> Boolean = { false },
    ): List<Message> {
        if (maxAgeMillis <= 0L) return emptyList()
        val cutoff = now - maxAgeMillis
        return messages.filter {
            it.direction == Direction.Incoming && !it.isMms && it.dateMillis < cutoff && isCode(it) && !isStarred(it)
        }
    }
}

/** Deletes old code messages from the system store, and keeps the repeating alarm in step. */
object CodeCleanup {
    private const val TAG = "CodeCleanup"
    private const val ACTION = "com.essage.action.CODE_CLEANUP"
    private const val INTERVAL_MS = AlarmManager.INTERVAL_FIFTEEN_MINUTES
    private const val BATCH = 500

    /** Arms (or cancels) the repeating alarm for [setting]. Inexact: a code lingers a little longer, no permission needed. */
    fun schedule(context: Context, setting: CodeAutoDelete) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pendingIntent(context)
        if (setting == CodeAutoDelete.Off) {
            alarms.cancel(intent)
        } else {
            alarms.setInexactRepeating(
                AlarmManager.RTC,
                System.currentTimeMillis() + INTERVAL_MS,
                INTERVAL_MS,
                intent,
            )
        }
    }

    internal fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, CodeCleanupReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Deletes what the current setting says is too old; returns how many messages went. */
    suspend fun run(app: EssageApp, now: Long = System.currentTimeMillis()): Int {
        val setting = app.settings.current.otpAutoDelete
        if (setting == CodeAutoDelete.Off) return 0
        val repository = app.telephony.repository
        val rules = app.data.otpRules.current()
        val spam = app.data.spam.filter()
        val old = repository.incomingSmsBefore(now - setting.millis, BATCH)
        val doomed = CodeCleanupSelection.select(
            messages = old,
            now = now,
            maxAgeMillis = setting.millis,
            isCode = { m ->
                // A sender on the spam numbers list is not "Codes", whatever the text says.
                val spammy = spam.allowedEntry(m.address) == null && spam.listedEntry(m.address) != null
                !spammy && OtpDetector.detect(m.body, m.address, rules.ruleFor(m.address))
                    ?.let { it.confidence >= OtpDetector.POPUP_THRESHOLD } == true
            },
        )
        for (m in doomed) {
            try {
                repository.deleteMessage(m.id, isMms = false)
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete code message ${m.id}", e)
            }
        }
        return doomed.size
    }
}

/** The alarm of [CodeCleanup]. */
class CodeCleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.essageApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                CodeCleanup.run(app)
            } catch (e: Exception) {
                Log.w("CodeCleanup", "Cleanup failed", e)
            } finally {
                pending.finish()
            }
        }
    }
}
