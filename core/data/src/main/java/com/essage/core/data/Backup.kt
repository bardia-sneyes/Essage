package com.essage.core.data

import android.net.Uri

/** Outcome of [Backup.export]. */
data class ExportResult(val sms: Int, val mms: Int)

/** Outcome of [Backup.import]. */
data class ImportResult(
    val smsRestored: Int,
    val mmsRestored: Int,
    /** Already on the phone (same address, date, body and type), not restored again. */
    val duplicatesSkipped: Int,
    /** Rows the provider refused. */
    val failed: Int,
    /** Pinned / archived / muted conversations, blocked senders and spam list entries taken from the backup. */
    val prefsRestored: Int,
)

/** Writing a backup needs the provider: the app must be the default SMS app to restore. */
class NotDefaultSmsAppException : IllegalStateException("Restoring messages needs Essage to be the default SMS app")

/**
 * Backup and restore of all messages to a JSON file the user picked (SAF
 * `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT` Uri). Both directions stream: memory use does
 * not grow with the number of messages (apart from 8 bytes per message for duplicate detection).
 * Both are cancellable and run on Dispatchers.IO; [progress] is called on that thread.
 */
interface Backup {

    /**
     * Writes every SMS, and with [includeMms] every sent/received MMS (text, addresses, subject),
     * plus conversation flags, blocked senders and the spam lists. MMS media is included only with
     * [includeAttachments] (makes the file much bigger).
     * @param progress (messages written, total messages)
     */
    suspend fun export(
        uri: Uri,
        includeMms: Boolean = true,
        includeAttachments: Boolean = false,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ExportResult

    /**
     * Restores a file written by [export] into the system provider, skipping messages already
     * present. Outgoing messages that were never sent come back as failed, never as queued.
     * @throws BackupFormatException for a file that is not an Essage backup or is newer.
     * @throws NotDefaultSmsAppException when Essage is not the default SMS app.
     */
    suspend fun import(
        uri: Uri,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ImportResult
}
