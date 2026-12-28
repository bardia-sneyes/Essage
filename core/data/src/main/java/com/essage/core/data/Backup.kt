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
    /**
     * Settings taken from the backup: pinned / archived / muted conversations (new or changed),
     * blocked senders, spam list entries, and drafts, scheduled messages, code rules and money labels that were not here yet.
     */
    val prefsRestored: Int,
    /** Messages left out because Essage was not the default SMS app (only that app may write them). */
    val needsDefault: Int = 0,
)

/** One message as the [BackupAnnotator] sees it while an export runs. */
data class BackupMessageInfo(
    val threadId: Long,
    /** The sender of an incoming message, the recipient of an outgoing one; for an MMS the first thread address. */
    val address: String?,
    /** SMS text, or the text parts of an MMS joined by new lines. */
    val body: String?,
    val dateMillis: Long,
    val isIncoming: Boolean,
    val isMms: Boolean,
)

/**
 * Adds fields to an export without core:data knowing what they mean (the app builds one for the
 * "export for analysis" file). Values are maps, lists, strings, numbers, booleans and enums; a null
 * value in a map is left out. Never needed to read a file back: importing ignores all of it.
 */
interface BackupAnnotator {

    /** Called before the first message is written, e.g. to load contacts and lists. */
    suspend fun prepare() {}

    /** Extra fields written as the message's `"analysis"` object; null or empty writes none. */
    suspend fun message(message: BackupMessageInfo): Map<String, Any?>?

    /** One entry per conversation for the top-level `"threads"` array, called after every message was seen. */
    suspend fun threads(): List<Map<String, Any?>>
}

/** Writing messages needs the provider: only the default SMS app may restore them. */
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
     * [includeAttachments] (makes the file much bigger). Drafts, waiting scheduled messages and per-sender code rules
     * come along when the data layer is wired to read them. With an [annotator] the file also carries its
     * per-message `"analysis"` objects and a `"threads"` array; it still restores like any backup.
     *
     * The file is written straight to [uri]; when the export fails or is cancelled the half-written
     * document is deleted.
     * @param progress (messages written, total messages)
     */
    suspend fun export(
        uri: Uri,
        includeMms: Boolean = true,
        includeAttachments: Boolean = false,
        annotator: BackupAnnotator? = null,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ExportResult

    /**
     * Restores a file written by [export] into the system provider, skipping messages already
     * present. Outgoing messages that were never sent come back as failed, never as queued.
     * @throws BackupFormatException for a file that is not an Essage backup or is newer.
     * When Essage is not the default SMS app, only settings and lists are restored and the
     * messages are counted in [ImportResult.needsDefault].
     */
    suspend fun import(
        uri: Uri,
        progress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ImportResult
}
