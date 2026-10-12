package com.essage.app.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Wipes a copied code from the clipboard after a delay, if it is still the code. Runs on a main
 * thread [Handler] inside the app process (like the code popup), so it ends if the system kills the
 * process first. One code at a time: a newer copy replaces the pending wipe.
 */
object ClipboardClearer {
    private val handler = Handler(Looper.getMainLooper())
    /** Clip changes this soon after arming are our own copy, not the user's. */
    private const val OWN_COPY_WINDOW_MS = 1_500L
    private var pending: Runnable? = null
    private var listener: ClipboardManager.OnPrimaryClipChangedListener? = null
    private var manager: ClipboardManager? = null
    private var copied: String = ""
    private var armedAt = 0L
    private var replaced = false

    /**
     * Call right before putting [code] on the clipboard. With [delayMillis] of 0 any earlier wipe
     * is dropped and nothing is scheduled.
     */
    fun arm(context: Context, code: String, delayMillis: Long) {
        val app = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) armOnMain(app, code, delayMillis) else handler.post { armOnMain(app, code, delayMillis) }
    }

    private fun armOnMain(context: Context, code: String, delayMillis: Long) {
        disarm()
        if (delayMillis <= 0L) return
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        manager = clipboard
        copied = code
        replaced = false
        armedAt = SystemClock.elapsedRealtime() // the copy that follows this call is ours
        val l = ClipboardManager.OnPrimaryClipChangedListener {
            if (SystemClock.elapsedRealtime() - armedAt > OWN_COPY_WINDOW_MS) replaced = true
        }
        listener = l
        clipboard.addPrimaryClipChangedListener(l)
        val run = Runnable { fire() }
        pending = run
        handler.postDelayed(run, delayMillis)
    }

    private fun fire() {
        val clipboard = manager ?: return
        val text = try {
            clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
        } catch (e: SecurityException) {
            null
        }
        val clear = ClipboardGuard.shouldClear(text, copied, replaced)
        disarm()
        if (!clear) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        } catch (e: RuntimeException) {
            Log.w("ClipboardClearer", "Could not clear the clipboard", e)
        }
    }

    private fun disarm() {
        pending?.let(handler::removeCallbacks)
        pending = null
        listener?.let { manager?.removePrimaryClipChangedListener(it) }
        listener = null
        manager = null
    }
}
