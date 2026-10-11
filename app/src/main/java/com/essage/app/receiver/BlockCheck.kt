package com.essage.app.receiver

import android.util.Log

/**
 * Runs a block-list check for a receiver. A failing check must never lose a message, so any
 * error counts as "not blocked".
 */
internal inline fun isBlocked(check: () -> Boolean): Boolean = try {
    check()
} catch (e: Exception) {
    Log.w("BlockCheck", "Block list check failed; keeping the message", e)
    false
}
