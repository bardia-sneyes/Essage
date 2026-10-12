package com.essage.app.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.SwitchRow
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import java.time.LocalDate

/** Export to / import from a JSON file the user picks; progress and outcome inline. */
@Composable
internal fun BackupSection(
    controller: BackupController,
    includeMedia: Boolean,
    onIncludeMediaChange: (Boolean) -> Unit,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_MIME)) { uri ->
        if (uri != null) controller.export(uri, includeMedia)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.import(uri)
    }
    BackupSectionContent(
        state = state,
        includeMedia = includeMedia,
        onIncludeMediaChange = onIncludeMediaChange,
        onExport = {
            controller.dismiss()
            exportLauncher.launch(BackupMessages.fileName(LocalDate.now()))
        },
        onImport = {
            controller.dismiss()
            // Some file managers label .json as plain text or octet-stream.
            importLauncher.launch(arrayOf(BACKUP_MIME, "text/plain", "application/octet-stream"))
        },
        onCancel = controller::cancel,
        onDismiss = controller::dismiss,
    )
}

/** The backup controls and the running / finished state, drawn from [state]. */
@Composable
internal fun BackupSectionContent(
    state: BackupState,
    includeMedia: Boolean,
    onIncludeMediaChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val busy = state is BackupState.Running

    Column(verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Text(
            "Every text and MMS, pins, mutes and blocked numbers, in one file you keep.",
            style = EssageTheme.typography.body.copy(fontSize = EssageTheme.typography.body.fontSize * 0.94f),
            color = colors.contentMuted,
        )
        SwitchRow(
            title = "Include MMS media",
            detail = "Pictures and video too; the file gets much bigger",
            checked = includeMedia,
            onCheckedChange = onIncludeMediaChange,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
            EssageButton(
                text = "Export",
                style = EssageButtonStyle.Accent,
                enabled = !busy,
                onClick = onExport,
            )
            EssageButton(
                text = "Import",
                style = EssageButtonStyle.Outline,
                enabled = !busy,
                onClick = onImport,
            )
        }
        when (val current = state) {
            BackupState.Idle -> Unit
            is BackupState.Running -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.s),
                ) {
                    Text(
                        text = (if (current.kind == BackupKind.Export) "Exporting " else "Importing ") +
                            BackupMessages.progress(current.done, current.total).replaceFirstChar { it.lowercase() },
                        style = EssageTheme.typography.label,
                        modifier = Modifier.weight(1f),
                    )
                    Tag(text = "Stop", onClick = onCancel)
                }
                LoadingBar()
            }
            is BackupState.Finished -> Outcome(text = current.message, failed = false, onDismiss = onDismiss)
            is BackupState.Failed -> Outcome(text = current.message, failed = true, onDismiss = onDismiss)
        }
    }
}

@Composable
private fun Outcome(text: String, failed: Boolean, onDismiss: () -> Unit) {
    val spacing = EssageTheme.spacing
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
        Tag(text = if (failed) "Failed" else "Done", accent = !failed, danger = failed)
        Text(
            text = text,
            style = EssageTheme.typography.body,
            color = if (failed) EssageTheme.colors.danger else EssageTheme.colors.content,
            modifier = Modifier.weight(1f),
        )
        Tag(text = "OK", onClick = onDismiss)
    }
}

private const val BACKUP_MIME = "application/json"
