package com.essage.app.inbox

import android.util.Log
import com.essage.core.data.FeedbackText
import com.essage.core.data.SpamLists
import com.essage.core.telephony.MessagesRepository
import kotlinx.coroutines.CancellationException

/**
 * "Report spam" and "Not spam" also teach the ad filter: the thread's latest texts from [sender]
 * are learned as texts to hide ([hide]) or to keep. Learning is a side effect of the report, so it
 * never fails it: a thread that can't be read teaches nothing.
 */
internal suspend fun SpamLists.learnFromThread(
    repository: MessagesRepository,
    threadId: Long,
    sender: String,
    hide: Boolean,
) {
    try {
        val texts = repository.threadSample(threadId, InboxClassifier.RECENT).incoming
            .filter { it.isNotBlank() }
            .map { FeedbackText(it, sender) }
        if (texts.isNotEmpty()) learn(texts, hide)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w("SpamTeaching", "Could not learn from the thread", e)
    }
}
