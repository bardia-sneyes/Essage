package com.essage.app.settings

import com.essage.core.data.BackupFormatException
import com.essage.core.data.ExportResult
import com.essage.core.data.ImportResult
import com.essage.core.data.NotDefaultSmsAppException
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException
import java.time.LocalDate
import java.util.Locale

class BackupMessagesTest {
    @Test
    fun fileName() {
        assertEquals("essage-backup-20261011.json", BackupMessages.fileName(LocalDate.of(2026, 10, 11)))
    }

    @Test
    fun exported() {
        assertEquals("Saved 1 text", BackupMessages.exported(ExportResult(sms = 1, mms = 0)))
        assertEquals("Saved 120 texts and 3 MMS", BackupMessages.exported(ExportResult(sms = 120, mms = 3)))
    }

    @Test
    fun imported() {
        assertEquals(
            "Restored 12 messages · 4 already here · 2 settings · 1 failed",
            BackupMessages.imported(ImportResult(10, 2, duplicatesSkipped = 4, failed = 1, prefsRestored = 2)),
        )
        assertEquals("Restored 0 messages", BackupMessages.imported(ImportResult(0, 0, 0, 0, 0)))
    }

    @Test
    fun failures() {
        assertEquals(
            "Restoring needs Essage to be your default SMS app",
            BackupMessages.failure(BackupKind.Import, NotDefaultSmsAppException()),
        )
        assertEquals(
            "Not an Essage backup, or made by a newer version (bad header)",
            BackupMessages.failure(BackupKind.Import, BackupFormatException("bad header")),
        )
        assertEquals("Couldn't open that file", BackupMessages.failure(BackupKind.Import, FileNotFoundException()))
        assertEquals("Couldn't write the backup: disk full", BackupMessages.failure(BackupKind.Export, IOException("disk full")))
        assertEquals("Import failed", BackupMessages.failure(BackupKind.Import, IllegalStateException()))
    }

    @Test
    fun progress() {
        assertEquals("Counting…", BackupMessages.progress(0, 0))
        assertEquals("1,204 / 5,000", BackupMessages.progress(1204, 5000, Locale.US))
    }
}
