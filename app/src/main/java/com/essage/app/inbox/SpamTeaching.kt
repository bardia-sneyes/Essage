package com.essage.app.inbox

import android.util.Log
import com.essage.core.data.FeedbackText
import com.essage.core.data.SpamLists
import com.essage.core.data.SpamMark
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.CancellationException

/**
 * "Report spam" ([spam]) or "Not spam" for the thread's [sender]. It also teaches the ad filter: the
 * thread's latest texts are learned as texts to hide or to keep. Learning is a side effect of the
 * report, so it never fails it: a thread that can't be read teaches nothing. Returns what changed,
 * for [SpamLists.undo].
 */
internal suspend fun SpamLists.judgeThread(
    repository: MessagesRepository,
    threadId: Long,
    sender: String,
    spam: Boolean,
): SpamMark {
    val texts = try {
        repository.threadSample(threadId, InboxClassifier.RECENT).incoming
            .filter { it.isNotBlank() }
            .map { FeedbackText(it, sender) }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w("SpamTeaching", "Could not learn from the thread", e)
        emptyList()
    }
    return judge(sender, spam, texts)
}
