package com.essage.app.util

/** The decision behind "clear the clipboard after copying a code". Pure. */
object ClipboardGuard {

    /**
     * Whether to wipe the clipboard now.
     *
     * [currentText] is the clipboard's text, or null when it holds something else, is empty, or
     * Android 10+ hides it from an app that is not in front. A readable clipboard is cleared only
     * if it still holds [copied]. A hidden one cannot be checked, so we go by whether anything
     * else was put there since ([replacedSince], tracked with a clip-changed listener): never
     * wipe something the user copied after the code.
     */
    fun shouldClear(currentText: String?, copied: String, replacedSince: Boolean): Boolean =
        if (currentText != null) currentText == copied else !replacedSince
}
