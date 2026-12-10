package com.essage.app.settings

import android.net.Uri
import android.util.Log
import com.essage.app.R
import com.essage.app.util.AppText
import com.essage.core.data.Backup
import com.essage.core.data.BackupAnnotator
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

    /** The user stopped it: not an error, shown neutrally. */
    data class Cancelled(val kind: BackupKind, val message: String) : BackupState
}

/** Words for backup outcomes. Pure. */
object BackupMessages {
    private val FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** The name offered in the "save as" picker. */
    fun fileName(date: LocalDate): String = "essage-backup-${FILE_DATE.format(date)}.json"

    /** The name offered for an "export for analysis" file. */
    fun analysisFileName(date: LocalDate): String = "essage-analysis-${FILE_DATE.format(date)}.json"

    fun cancelled(kind: BackupKind): String =
        AppText.get(if (kind == BackupKind.Export) R.string.set_backup_cancelled_export else R.string.set_backup_cancelled_import)

    fun exported(result: ExportResult): String {
        val texts = AppText.plural(R.plurals.set_backup_texts, result.sms)
        return if (result.mms > 0) {
            AppText.get(R.string.set_backup_saved_with_mms, texts, AppText.plural(R.plurals.set_backup_mms, result.mms))
        } else {
            AppText.get(R.string.set_backup_saved, texts)
        }
    }

    fun imported(result: ImportResult): String = buildList {
        add(AppText.plural(R.plurals.set_backup_restored, result.smsRestored + result.mmsRestored))
        if (result.duplicatesSkipped > 0) add(AppText.get(R.string.set_backup_already_here, result.duplicatesSkipped))
        if (result.prefsRestored > 0) add(AppText.plural(R.plurals.set_backup_settings, result.prefsRestored))
        if (result.failed > 0) add(AppText.get(R.string.set_backup_failed_count, result.failed))
        if (result.needsDefault > 0) add(AppText.plural(R.plurals.set_backup_needs_default, result.needsDefault))
    }.joinToString(" · ")

    fun failure(kind: BackupKind, error: Throwable): String = when (error) {
        is NotDefaultSmsAppException -> AppText.get(R.string.set_backup_not_default)
        is BackupFormatException -> AppText.get(R.string.set_backup_bad_format, error.message.toString())
        is FileNotFoundException -> AppText.get(R.string.set_backup_cant_open)
        is SecurityException -> AppText.get(R.string.set_backup_no_permission)
        is IOException -> AppText.get(if (kind == BackupKind.Export) R.string.set_backup_cant_write else R.string.set_backup_cant_read) +
            error.message?.let { ": $it" }.orEmpty()
        else -> AppText.get(if (kind == BackupKind.Export) R.string.set_backup_export_failed else R.string.set_backup_import_failed) +
            error.message?.let { ": $it" }.orEmpty()
    }

    /** Progress line: "1,204 / 5,000" or "Counting…" before the total is known. */
    fun progress(done: Int, total: Int, locale: Locale = Locale.getDefault()): String =
        if (total <= 0) AppText.get(R.string.set_backup_counting) else String.format(locale, "%,d / %,d", done, total)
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

    /**
     * The normal backup plus per-message and per-thread analysis from the annotator [annotator]
     * builds (it needs the app's lists and inbox, so it is made here, in the app scope, not by the screen).
     */
    fun exportForAnalysis(uri: Uri, annotator: suspend () -> BackupAnnotator) = start(BackupKind.Export) {
        val result = backup.export(
            uri,
            includeMms = true,
            includeAttachments = false,
            annotator = annotator(),
            progress = progress(BackupKind.Export),
        )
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
                // Set before rethrowing, so the screen shows a neutral "stopped" instead of an error.
                _state.value = BackupState.Cancelled(kind, BackupMessages.cancelled(kind))
                throw e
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
