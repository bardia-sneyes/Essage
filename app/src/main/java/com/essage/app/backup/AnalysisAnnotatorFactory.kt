package com.essage.app.backup

import com.essage.app.EssageApp
import com.essage.app.inbox.InboxLists
import com.essage.core.data.BackupAnnotator
import com.essage.core.data.ParticipantKey
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.withoutSpamLists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How long the end of the export waits for the inbox to be sorted for real. */
private const val INBOX_WAIT_MILLIS = 30_000L

/**
 * The annotator for "export for analysis", wired to the app's live lists, rules and inbox.
 * Touching [EssageApp.inbox] here starts sorting it, so it is usually settled by the time the
 * thread analysis is written after the messages.
 */
internal suspend fun createAnalysisAnnotator(app: EssageApp): BackupAnnotator = withContext(Dispatchers.IO) {
    val canRead = app.canReadMessages()
    if (canRead) app.inbox
    val repository = app.telephony.repository
    val blocked = app.data.blocking.blocked().first().mapTo(HashSet()) { ParticipantKey.normalize(it) }
    AnalysisAnnotator(
        spam = app.data.spam.filter(),
        otpRules = app.data.otpRules.current(),
        rules = Intelligence.engine.categorizer.withoutSpamLists(),
        blocked = blocked,
        contactName = { address -> repository.recipient(address).displayName },
        inbox = {
            val lists = if (!canRead) {
                null
            } else {
                withTimeoutOrNull(INBOX_WAIT_MILLIS) { app.inbox.lists.filterNotNull().first { it.settled } }
                    ?: app.inbox.lists.value
            }
            if (lists == null) emptyList<AnalysisThread>() to false else lists.threads() to lists.settled
        },
    )
}

private fun InboxLists.threads(): List<AnalysisThread> =
    (pinned + inbox).filter { it.threadId >= 0 }.map { AnalysisThread(it, archived = false) } +
        archived.filter { it.threadId >= 0 }.map { AnalysisThread(it, archived = true) }
