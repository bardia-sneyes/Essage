package com.essage.app.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.essage.app.EssageApp

/**
 * Copies [text] and flags it as sensitive, which keeps it out of the clipboard preview on
 * Android 13+ (and on some earlier OEM builds that read the same extra). Used for one-time codes,
 * so it also honours "Clear the clipboard after copying" (see [ClipboardClearer]).
 */
fun copySensitive(context: Context, text: String, label: String = "code") {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText(label, text)
    val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ClipDescription.EXTRA_IS_SENSITIVE
    } else {
        "android.content.extra.IS_SENSITIVE"
    }
    clip.description.extras = PersistableBundle().apply { putBoolean(sensitiveKey, true) }
    // Armed first so its listener sees (and ignores) our own copy; wipes the code later if asked to.
    val clearAfter = (context.applicationContext as? EssageApp)?.settings?.current?.otpClearClipboard?.millis ?: 0L
    ClipboardClearer.arm(context, text, clearAfter)
    clipboard.setPrimaryClip(clip)
}

/** Plain copy, for message text the user picked on purpose. */
fun copyPlain(context: Context, text: String, label: String = "message") {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
