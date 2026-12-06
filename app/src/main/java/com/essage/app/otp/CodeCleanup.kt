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
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit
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

/**
 * Deletes old code messages from the system store, on an hourly WorkManager job that survives
 * reboots and runs without a standing alarm. [schedule] keeps the job in step with the settings.
 */
object CodeCleanup {
    private const val TAG = "CodeCleanup"
    private const val WORK_NAME = "code-cleanup"
    private const val INTERVAL_HOURS = 1L
    private const val BATCH = 500

    /** The repeating alarm of earlier versions; cancelled on upgrade. */
    private const val LEGACY_ACTION = "com.essage.action.CODE_CLEANUP"

    /** Caps one run at this many pages, so a huge store cannot hold the job for long. */
    private const val MAX_PAGES = 20

    /**
     * Keeps the hourly job queued while any clean-up is [enabled] (old codes or old messages), or
     * cancels it. Queued work is kept as it is, so calling this on every start is cheap. Also
     * cancels the repeating alarm an older version left behind.
     */
    fun schedule(context: Context, enabled: Boolean) {
        cancelLegacyAlarm(context)
        try {
            val work = WorkManager.getInstance(context)
            if (!enabled) {
                work.cancelUniqueWork(WORK_NAME)
            } else {
                work.enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.KEEP,
                    PeriodicWorkRequestBuilder<CodeCleanupWorker>(INTERVAL_HOURS, TimeUnit.HOURS).build(),
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not schedule the clean-up", e)
        }
    }

    /** Drops the 15-minute alarm of versions before the WorkManager job, if one is still set. */
    private fun cancelLegacyAlarm(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, CodeCleanupReceiver::class.java).setAction(LEGACY_ACTION),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarms.cancel(intent)
        intent.cancel()
    }

    /** Deletes old codes and old messages as the settings say; returns how many messages went. */
    suspend fun run(app: EssageApp, now: Long = System.currentTimeMillis()): Int = withContext(Dispatchers.IO) {
        val old = try {
            MessageCleanup.deleteOld(app, now)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not delete old messages", e)
            0
        }
        old + runCodes(app, now)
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
                    // Counted only when the provider really removed it.
                    if (repository.deleteMessage(m.id, isMms = false)) deleted++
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

/** The worker behind [CodeCleanup]. */
class CodeCleanupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        try {
            CodeCleanup.run(applicationContext.essageApp)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w("CodeCleanup", "Cleanup failed", e)
        }
        // A failed run is simply tried again next hour.
        return Result.success()
    }
}

/**
 * The alarm of earlier versions. Still declared in the manifest, so an alarm that was set before
 * the update and has not been cancelled yet finds its receiver instead of crashing; [CodeCleanup.schedule]
 * cancels it at the next start.
 */
class CodeCleanupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.essageApp
        val pending = goAsync()
        app.appScope.launch(Dispatchers.IO) {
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
