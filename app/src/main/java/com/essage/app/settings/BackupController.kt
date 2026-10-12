package com.essage.app.settings

import android.net.Uri
import android.util.Log
import com.essage.core.data.Backup
import com.essage.core.data.BackupFormatException
import com.essage.core.data.ExportResult
import com.essage.core.data.ImportResult
import com.essage.core.data.NotDefaultSmsAppException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class BackupKind { Export, Import }

sealed interface BackupState {
    data object Idle : BackupState

    /** [total] is 0 until the count is known. */
    data class Running(val kind: BackupKind, val done: Int, val total: Int) : BackupState

    data class Finished(val kind: BackupKind, val message: String) : BackupState

    data class Failed(val kind: BackupKind, val message: String) : BackupState
}

/** Words for backup outcomes. Pure. */
object BackupMessages {
    private val FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** The name offered in the "save as" picker. */
    fun fileName(date: LocalDate): String = "essage-backup-${FILE_DATE.format(date)}.json"

    fun exported(result: ExportResult): String =
        "Saved ${count(result.sms, "text")}" + if (result.mms > 0) " and ${count(result.mms, "MMS", "MMS")}" else ""

    fun imported(result: ImportResult): String = buildList {
        add("Restored ${count(result.smsRestored + result.mmsRestored, "message")}")
        if (result.duplicatesSkipped > 0) add("${result.duplicatesSkipped} already here")
        if (result.prefsRestored > 0) add(count(result.prefsRestored, "setting"))
        if (result.failed > 0) add("${result.failed} failed")
    }.joinToString(" · ")

    fun failure(kind: BackupKind, error: Throwable): String = when (error) {
        is NotDefaultSmsAppException -> "Restoring needs Essage to be your default SMS app"
        is BackupFormatException -> "Not an Essage backup, or made by a newer version (${error.message})"
        is FileNotFoundException -> "Couldn't open that file"
        is SecurityException -> "No permission to read or write that file"
        is IOException -> (if (kind == BackupKind.Export) "Couldn't write the backup" else "Couldn't read the backup") +
            error.message?.let { ": $it" }.orEmpty()
        else -> (if (kind == BackupKind.Export) "Export failed" else "Import failed") +
            error.message?.let { ": $it" }.orEmpty()
    }

    /** "1 text", "3 texts". */
    fun count(n: Int, one: String, many: String = one + "s"): String = "$n " + if (n == 1) one else many

    /** Progress line: "1,204 / 5,000" or "Counting…" before the total is known. */
    fun progress(done: Int, total: Int, locale: Locale = Locale.getDefault()): String =
        if (total <= 0) "Counting…" else String.format(locale, "%,d / %,d", done, total)
}

/**
 * Runs one backup export or import at a time in the application scope, so leaving Settings
 * doesn't cancel it; [state] carries progress and the outcome back to whichever screen looks.
 */
class BackupController(
    private val backup: Backup,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    private var job: Job? = null

    val running: Boolean get() = _state.value is BackupState.Running

    fun export(uri: Uri, includeMedia: Boolean) = start(BackupKind.Export) {
        val result = backup.export(uri, includeMms = true, includeAttachments = includeMedia, progress = progress(BackupKind.Export))
        BackupMessages.exported(result)
    }

    fun import(uri: Uri) = start(BackupKind.Import) {
        val result = backup.import(uri, progress = progress(BackupKind.Import))
        BackupMessages.imported(result)
    }

    fun cancel() {
        job?.cancel()
    }

    /** Clears a finished or failed outcome once it has been seen. */
    fun dismiss() {
        if (!running) _state.value = BackupState.Idle
    }

    private fun progress(kind: BackupKind): (Int, Int) -> Unit = { done, total ->
        _state.value = BackupState.Running(kind, done, total)
    }

    private fun start(kind: BackupKind, work: suspend () -> String) {
        if (running) return
        _state.value = BackupState.Running(kind, 0, 0)
        job = scope.launch {
            _state.value = try {
                BackupState.Finished(kind, work())
            } catch (e: CancellationException) {
                BackupState.Failed(kind, "Cancelled")
            } catch (e: Exception) {
                Log.e(TAG, "$kind failed", e)
                BackupState.Failed(kind, BackupMessages.failure(kind, e))
            }
        }
    }

    private companion object {
        const val TAG = "Backup"
    }
}
