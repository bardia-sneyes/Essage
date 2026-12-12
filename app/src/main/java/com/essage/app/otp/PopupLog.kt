package com.essage.app.otp

import android.app.ActivityManager
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.essage.app.EssageApp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * What happened to the last few code popups, kept on the phone so a popup that misbehaved can be
 * explained afterwards without a computer: Settings > Codes > Copy popup log. Holds timings and
 * process states only, never a code or a message.
 *
 * Only kept while popups are on (the log explains popups); every incoming text adds a handful of
 * lines, so they are written to disk together a moment later rather than one file write each.
 */
object PopupLog {
    private const val FILE = "popup-log.txt"
    private const val MAX_LINES = 300
    private const val WRITE_DELAY_MS = 1_000L
    private val lines = ArrayDeque<String>()
    private var loaded = false
    private var writeScheduled = false
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    // Off the main thread, which may be drawing the popup; in order.
    private val disk = Executors.newSingleThreadScheduledExecutor()

    fun add(context: Context, event: String) {
        Log.i("PopupLog", event)
        val app = context.applicationContext
        if (!enabled(app)) return
        val line = "${synchronized(time) { time.format(Date()) }}  $event"
        disk.execute {
            synchronized(this) {
                load(app)
                lines.addLast(line)
                while (lines.size > MAX_LINES) lines.removeFirst()
                if (!writeScheduled) {
                    writeScheduled = true
                    disk.schedule({ write(app) }, WRITE_DELAY_MS, TimeUnit.MILLISECONDS)
                }
            }
        }
    }

    /** With popups off there is nothing to explain. */
    private fun enabled(app: Context): Boolean = (app as? EssageApp)?.settings?.current?.let { it.otpOverlay || it.bankCards } ?: true

    private fun write(app: Context) = synchronized(this) {
        writeScheduled = false
        try {
            File(app.filesDir, FILE).writeText(lines.joinToString("\n"))
        } catch (e: Exception) {
            Log.w("PopupLog", "Could not save", e)
        }
    }

    fun text(context: Context): String = synchronized(this) {
        load(context)
        lines.joinToString("\n")
    }

    /** How Android ranks Essage right now, e.g. "foreground service" or "cached". */
    fun importance(): String {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return when (info.importance) {
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "foreground"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE -> "foreground service"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "visible"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE -> "perceptible"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "service"
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "cached"
            else -> "importance ${info.importance}"
        }
    }

    fun since(start: Long): Long = SystemClock.uptimeMillis() - start

    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        try {
            val file = File(context.filesDir, FILE)
            if (file.exists()) file.readLines().takeLast(MAX_LINES).forEach(lines::addLast)
        } catch (e: Exception) {
            Log.w("PopupLog", "Could not read", e)
        }
    }
}
