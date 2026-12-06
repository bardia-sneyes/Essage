package com.essage.app.cleanup

import android.util.Log
import com.essage.app.EssageApp
import com.essage.app.inbox.InboxLists
import com.essage.app.settings.OldMessagesAutoDelete
import com.essage.app.settings.SpamAutoDelete
import com.essage.core.data.StarredMessage
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * "Clean up" in Settings: spam and every message past a chosen age leave the phone by
 * themselves. Starred messages and pinned conversations always stay.
 */
object MessageCleanup {
    private const val TAG = "MessageCleanup"

    /** How long the spam sweep waits for the inbox to be read for real (a big inbox takes a while). */
    private const val INBOX_WAIT_MILLIS = 60_000L

    /** Spam threads deleted per provider call, so one sweep is many short deletes rather than one long one. */
    private const val SPAM_BATCH = 40

    /** Old-message sweeps go year by year from here (before this nothing is expected, the last step catches the rest). */
    private const val FIRST_CUTOFF_MILLIS = 1_167_609_600_000L // 2007-01-01
    private const val CUTOFF_STEP_MILLIS = 365L * 24 * 60 * 60 * 1000

    /**
     * The cutoffs to delete "before", oldest first, ending at [cutoffMillis]: each deletes one more
     * year of messages than the one before. Pure.
     */
    fun cutoffSteps(
        cutoffMillis: Long,
        firstMillis: Long = FIRST_CUTOFF_MILLIS,
        stepMillis: Long = CUTOFF_STEP_MILLIS,
    ): List<Long> {
        val steps = ArrayList<Long>()
        var next = firstMillis + stepMillis
        while (next < cutoffMillis) {
            steps += next
            next += stepMillis
        }
        steps += cutoffMillis
        return steps
    }

    /** Threads the inbox files under spam, unless pinned. Pure. */
    fun spamThreads(lists: InboxLists): List<Long> =
        (lists.inbox + lists.archived).filter { it.isSpam && !it.isPinned }.map { it.threadId }

    /** Threads that are spam in both [first] and [second]; a thread that left either is spared. Pure. */
    fun confirmedSpam(first: InboxLists, second: InboxLists): List<Long> {
        val again = spamThreads(second).toHashSet()
        return spamThreads(first).filter { it in again }
    }

    /** Starred message ids, split by kind. Pure. */
    fun starredIds(starred: List<StarredMessage>): Pair<List<Long>, List<Long>> {
        val (mms, sms) = starred.partition { it.isMms }
        return sms.map { it.messageId } to mms.map { it.messageId }
    }

    /**
     * Deletes messages older than "Delete old messages" allows, a year at a time (oldest first);
     * returns how many went. [onProgress] gets (steps done, steps in all) after each batch.
     */
    suspend fun deleteOld(
        app: EssageApp,
        now: Long = System.currentTimeMillis(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val setting = app.settings.current.oldMessagesAutoDelete
        if (setting == OldMessagesAutoDelete.Off) return 0
        val pinned = app.data.conversations.pinnedThreadIds().first()
        val (sms, mms) = starredIds(app.data.starred.changes().first())
        val steps = cutoffSteps(now - setting.millis)
        var deleted = 0
        steps.forEachIndexed { i, cutoff ->
            currentCoroutineContext().ensureActive()
            deleted += app.telephony.repository.deleteBefore(
                beforeMillis = cutoff,
                keepThreads = pinned,
                keepSms = sms,
                keepMms = mms,
            )
            onProgress(i + 1, steps.size)
        }
        if (deleted > 0) Log.i(TAG, "Deleted $deleted old messages")
        return deleted
    }

    /**
     * Deletes spam older than "Delete spam" allows, once the inbox has been read live: a saved
     * or latest-message-only guess never counts, since the deletion cannot be undone.
     */
    suspend fun deleteSpam(
        app: EssageApp,
        now: Long = System.currentTimeMillis(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Int {
        val setting = app.settings.current.spamAutoDelete
        if (setting == SpamAutoDelete.Off || !app.canReadMessages()) return 0
        val settled = withTimeoutOrNull(INBOX_WAIT_MILLIS) {
            app.inbox.lists.filterNotNull().first { it.settled }
        } ?: return 0
        if (spamThreads(settled).isEmpty()) return 0
        val (sms, mms) = starredIds(app.data.starred.changes().first())
        // Judged again just before deleting: a thread marked not-spam meanwhile stays.
        val latest = app.inbox.lists.value?.takeIf { it.settled } ?: return 0
        val threads = confirmedSpam(settled, latest)
        if (threads.isEmpty()) return 0
        // A batch of threads at a time: a long delete holds the provider and cannot be stopped half way.
        var deleted = 0
        var done = 0
        threads.chunked(SPAM_BATCH).forEach { batch ->
            currentCoroutineContext().ensureActive()
            deleted += app.telephony.repository.deleteBefore(
                beforeMillis = now - setting.millis,
                onlyThreads = batch,
                keepSms = sms,
                keepMms = mms,
            )
            done += batch.size
            onProgress(done, threads.size)
        }
        if (deleted > 0) Log.i(TAG, "Deleted $deleted spam messages")
        return deleted
    }
}
