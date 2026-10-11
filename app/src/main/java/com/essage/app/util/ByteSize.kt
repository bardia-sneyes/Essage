package com.essage.app.util

import java.util.Locale

/** Human file sizes for MMS: "900 B", "120 KB", "1.4 MB" (1 KB = 1024 bytes). */
object ByteSize {
    private const val KB = 1024L
    private const val MB = 1024L * 1024L

    fun format(bytes: Long): String = when {
        bytes < 0 -> "?"
        bytes < KB -> "$bytes B"
        // Round to the nearest KB, but never call something under a megabyte "1024 KB".
        bytes < MB -> "${((bytes + KB / 2) / KB).coerceAtMost(KB - 1)} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes.toDouble() / MB)
    }
}
