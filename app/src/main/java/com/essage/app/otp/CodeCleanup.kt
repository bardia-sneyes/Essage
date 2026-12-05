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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.essage.app.cleanup.MessageCleanup

/** Which stored messages "Auto-delete codes" removes. Pure. */
object CodeCleanupSelection {

    /**
     * The messages of [messages] to delete at [now]: received, older than [maxAgeMillis], and a
     * one-time code ([isCode]). Anything [isStarred] is kept. A [maxAgeMillis] of 0 means the
     * feature is off.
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

    /** Caps one run at this many pages, so a huge store cannot hold the alarm for long. */
    private const val MAX_PAGES = 20

    /**
     * Arms the repeating alarm while any clean-up is [enabled] (old codes or old messages), or
     * cancels it. Inexact: a message lingers a little longer, no permission needed.
     */
    fun schedule(context: Context, enabled: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = pendingIntent(context)
        if (!enabled) {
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

    /** Deletes old codes and old messages as the settings say; returns how many messages went. */
    suspend fun run(app: EssageApp, now: Long = System.currentTimeMillis()): Int {
        val old = try {
            MessageCleanup.deleteOld(app, now)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not delete old messages", e)
            0
        }
        return old + runCodes(app, now)
    }

    private suspend fun runCodes(app: EssageApp, now: Long): Int {
        val setting = app.settings.current.otpAutoDelete
        if (setting == CodeAutoDelete.Off) return 0
        val starred = app.data.starred.changes().first().filter { !it.isMms }.mapTo(HashSet()) { it.messageId }
        val repository = app.telephony.repository
        val rules = app.data.otpRules.current()
        val spam = app.data.spam.filter()
        val cutoff = now - setting.millis
        val isCode = { m: Message ->
            // A sender on the spam numbers list is not "Codes", whatever the text says.
            val spammy = spam.allowedEntry(m.address) == null && spam.listedEntry(m.address) != null
            !spammy && OtpDetector.detect(m.body, m.address, rules.ruleFor(m.address))
                ?.let { it.confidence >= OtpDetector.POPUP_THRESHOLD } == true
        }
        var deleted = 0
        var last: Message? = null
        // Page through all old texts so codes behind a window of ordinary ones are reached too.
        repeat(MAX_PAGES) {
            val page = repository.incomingSmsBefore(
                beforeMillis = cutoff,
                limit = BATCH,
                afterMillis = last?.dateMillis ?: 0L,
                afterId = last?.id ?: -1L,
            )
            if (page.isEmpty()) return deleted
            val doomed = CodeCleanupSelection.select(
                messages = page,
                now = now,
                maxAgeMillis = setting.millis,
                isCode = isCode,
                isStarred = { it.id in starred },
            )
            for (m in doomed) {
                try {
                    repository.deleteMessage(m.id, isMms = false)
                    deleted++
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Could not delete code message ${m.id}", e)
                }
            }
            if (page.size < BATCH) return deleted
            last = page.last()
        }
        return deleted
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
