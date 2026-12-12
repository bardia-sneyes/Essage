package com.essage.app.util

import androidx.annotation.StringRes
import com.essage.app.R
import com.essage.core.designsystem.theme.localDigits
import java.util.Locale

/** Human file sizes: "900 B", "120 KB", "1.4 MB" (1 KB = 1024 bytes), in the words and digits of the app's language. */
object ByteSize {
    private const val KB = 1024L
    private const val MB = 1024L * 1024L

    fun format(bytes: Long, locale: Locale = Locale.getDefault()): String = when {
        bytes < 0 -> "?"
        bytes < KB -> size("$bytes", R.string.size_bytes, "B", locale)
        // Round to the nearest KB, but never call something under a megabyte "1024 KB".
        bytes < MB -> size("${((bytes + KB / 2) / KB).coerceAtMost(KB - 1)}", R.string.size_kilobytes, "KB", locale)
        else -> size(String.format(Locale.ROOT, "%.1f", bytes.toDouble() / MB), R.string.size_megabytes, "MB", locale)
    }

    private fun size(number: String, @StringRes unit: Int, english: String, locale: Locale): String =
        // Plain JVM tests have no resources installed.
        localDigits(number, locale) + " " + AppText.getFor(locale, unit).ifEmpty { english }
}
