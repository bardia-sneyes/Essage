package com.essage.app.otp

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.Choreographer
import android.view.ContextThemeWrapper
import android.view.WindowManager
import android.window.TrustedPresentationThresholds
import androidx.annotation.MainThread
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.util.copySensitive
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.otp.SenderOtpRule
import kotlinx.coroutines.launch
import java.util.function.Consumer

/**
 * The OTP card drawn over whatever app is in front, via a TYPE_APPLICATION_OVERLAY window.
 * Needs the "Display over other apps" permission; callers check [Settings.canDrawOverlays].
 * One card at a time: a newer code replaces the one on screen.
 */
object OtpOverlay {
    private var current: OverlayWindow? = null

    /** Returns false if the window could not be added (no permission, or the system refused). */
    @MainThread
    fun show(
        context: Context,
        sender: String,
        code: String,
        alreadyCopied: Boolean = false,
        /** The sender's address and the message text; with them the card offers "Not the code?". */
        address: String? = null,
        body: String? = null,
        /** The popup was added but never showed in time and is gone; nothing has alerted yet. */
        onUnseen: () -> Unit = {},
        /** Once, when the popup is gone for any reason (only if this returns true). */
        onGone: () -> Unit = {},
    ): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        current?.remove("a newer code")
        val window = OverlayWindow(app, sender, code, alreadyCopied, address, body, onUnseen, onGone) { removed ->
            if (current === removed) current = null
        }
        return if (window.attach()) {
            current = window
            true
        } else {
            false
        }
    }

    @MainThread
    fun dismiss() {
        current?.remove("dismissed in app")
    }

    val isShowing: Boolean get() = current != null

    /** Tests: Robolectric never draws a window; true acts as if it drew, false as if it was hidden. */
    @VisibleForTesting
    internal var drawnForTest: Boolean? = null
}

/** How long a new popup has to reach the screen before it counts as hidden (see OverlayWindow.checkSeen). */
private const val SHOW_GRACE_MS = 2_500L

private const val TAG = "OtpOverlay"

private const val WATCH_MS = 250L
private const val STALL_MS = 500L
private const val PAUSE_MS = 1_000L

/** About the card's own time on screen (8s), for a card whose frames stopped. */
private const val STUCK_LIFE_MS = 10_000L

/** No popup stays longer, whatever happens to its frames (it leaves by itself after about 8s). */
private const val MAX_LIFE_MS = 60_000L

// On screen means: the card's layer at least half opaque, at least a quarter of it uncovered,
// for a moment. The card's own entrance runs inside the layer and doesn't count against it.
private const val MIN_ALPHA = 0.5f
private const val MIN_FRACTION_SHOWN = 0.25f
private const val STABLE_MS = 50

private class OverlayWindow(
    private val context: Context,
    private val sender: String,
    private val code: String,
    private val alreadyCopied: Boolean,
    private val address: String?,
    private val body: String?,
    private val onUnseen: () -> Unit,
    private val onGone: () -> Unit,
    private val onRemoved: (OverlayWindow) -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val view = ComposeView(ContextThemeWrapper(context, R.style.Theme_Essage))
    private var attached = false
    private var removed = false
    private var drawn = false
    private var addedAt = 0L
    private var draws = 0
    private var lastDrawAt = 0L
    private val onDraw = ViewTreeObserver.OnDrawListener {
        drawn = true
        draws++
        lastDrawAt = SystemClock.uptimeMillis()
        if (draws == 1) log("Popup first frame +${PopupLog.since(addedAt)} ms")
    }

    private fun log(event: String) = PopupLog.add(context, event)

    /**
     * Redraws the window on every vsync while the card is up.
     *
     * The card stuck on its first frame until it was touched, and a plain invalidate() brought it
     * back: the process and its vsync were fine, the window just stopped asking to draw. Compose
     * marks a layer dirty and asks the window for a draw only when the layer wasn't dirty already.
     * When the window skips a draw (its surface isn't ready yet, as with a fresh overlay window
     * that the system is still showing), the layer stays marked dirty, so no later animation frame
     * asks again. Invalidating the root view every frame redraws whatever is dirty, so a skipped
     * draw costs one frame instead of the whole animation. The card animates every frame anyway
     * (its border sweeps, its clock drains), so this adds no drawing.
     */
    private var vsyncs = 0
    private var lastVsyncAt = 0L
    private val pump = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (removed) return
            vsyncs++
            lastVsyncAt = SystemClock.uptimeMillis()
            // The ComposeView and the AndroidComposeView inside it, whose draw updates the layers.
            view.invalidate()
            for (i in 0 until view.childCount) view.getChildAt(i).invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    /**
     * With [pump] running, a gap in draws means vsync itself stopped or the system stopped
     * drawing the window. Each tick nudges such a window and logs what Android thought of Essage
     * then; a tick that itself comes late means the whole process was paused (frozen).
     */
    private var lastTick = 0L
    private var stalled = false

    // With animations removed in system settings the card holds still, and stillness means nothing.
    private val animates = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
    private val watchdog = object : Runnable {
        override fun run() {
            if (removed) return
            val now = SystemClock.uptimeMillis()
            val late = if (lastTick == 0L) 0L else now - lastTick - WATCH_MS
            if (late > PAUSE_MS) log("Main thread paused $late ms, process: ${PopupLog.importance()}")
            lastTick = now
            if (animates && draws > 0 && now - lastDrawAt > STALL_MS) {
                if (!stalled) {
                    stalled = true
                    val vsync = if (now - lastVsyncAt > STALL_MS) "no vsync either" else "vsync still arriving"
                    log("Draws stopped ${now - lastDrawAt} ms ago (after $draws), $vsync, process: ${PopupLog.importance()}")
                }
                view.invalidate()
                // The card's own clock runs on frames: a stuck card leaves on this one.
                if (now - addedAt > STUCK_LIFE_MS) {
                    remove("frames stopped")
                    return
                }
            } else if (stalled) {
                stalled = false
                log("Frames back after a nudge")
            }
            mainHandler.postDelayed(this, WATCH_MS)
        }
    }

    /**
     * Android 15+: the system says when the card is really on the display. An app that hides
     * other apps' popups (banking, payments) hides the window's surface, but the window still
     * draws, so a draw alone can't tell a hidden popup from a shown one.
     */
    private var presented = false
    private val presentation: Consumer<Boolean>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            Consumer { onScreen ->
                if (onScreen && !presented) {
                    presented = true
                    log("Popup on screen +${PopupLog.since(addedAt)} ms")
                }
            }
        } else {
            null
        }
    private var presentationListening = false
    private val onAttach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) listenForPresentation()
        }

        override fun onViewDetachedFromWindow(v: View) = Unit
    }

    /**
     * A popup that isn't on screen by now (another app hides popups, or the screen went off)
     * would arrive late, so it never shows.
     */
    private val checkSeen = Runnable {
        if (removed) return@Runnable
        val seen = OtpOverlay.drawnForTest
            ?: if (presentationListening) presented else drawn && view.windowVisibility == View.VISIBLE
        if (!seen) {
            log("Popup not on screen after $SHOW_GRACE_MS ms (drawn: $drawn); dropped, notification alerts")
            remove("hidden")
            onUnseen()
        }
    }

    /**
     * The card leaves by itself on frame time; this is the backstop on the main thread's clock,
     * for a window whose frames stopped (a process frozen by the system, a stalled render).
     */
    private val expire = Runnable {
        remove("outlived its time")
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun listenForPresentation() {
        val listener = presentation ?: return
        val token = view.windowToken ?: return
        try {
            windowManager?.registerTrustedPresentationListener(
                token,
                TrustedPresentationThresholds(MIN_ALPHA, MIN_FRACTION_SHOWN, STABLE_MS),
                context.mainExecutor,
                listener,
            )
            presentationListening = true
        } catch (e: RuntimeException) {
            // Fall back to watching draws.
            log("No presentation reports: $e")
        }
    }

    fun attach(): Boolean {
        if (windowManager == null) return false
        owner.create()
        view.setViewTreeLifecycleOwner(owner)
        view.setViewTreeSavedStateRegistryOwner(owner)
        view.setViewTreeViewModelStoreOwner(owner)
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        val settingsFlow = context.essageApp.settings.settings
        view.setContent {
            val settings by settingsFlow.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            EssageTheme(darkTheme = dark, textScale = settings.textSize.scale) {
                OtpCard(
                    sender = sender,
                    code = code,
                    initiallyCopied = alreadyCopied,
                    onCopy = { picked -> copySensitive(context, picked) },
                    onDismissed = { mainHandler.post { remove("dismissed") } },
                    body = body,
                    onPick = { index, number ->
                        if (address != null) {
                            context.essageApp.appScope.launch {
                                context.essageApp.data.otpRules.set(address, SenderOtpRule.Pick(index, number.code.length))
                            }
                        }
                    },
                    onNoCode = {
                        if (address != null) {
                            context.essageApp.appScope.launch {
                                context.essageApp.data.otpRules.set(address, SenderOtpRule.Never)
                            }
                        }
                    },
                )
            }
        }
        return try {
            view.viewTreeObserver.addOnDrawListener(onDraw)
            view.addOnAttachStateChangeListener(onAttach)
            addedAt = SystemClock.uptimeMillis()
            windowManager.addView(view, layoutParams())
            attached = true
            owner.resume()
            log("Popup added, process: ${PopupLog.importance()}")
            mainHandler.postDelayed(checkSeen, SHOW_GRACE_MS)
            mainHandler.postDelayed(expire, MAX_LIFE_MS)
            mainHandler.postDelayed(watchdog, WATCH_MS)
            Choreographer.getInstance().postFrameCallback(pump)
            true
        } catch (e: RuntimeException) {
            // BadTokenException / SecurityException when the permission was revoked meanwhile.
            Log.w(TAG, "Could not add overlay window", e)
            log("Popup not added: $e")
            owner.destroy()
            removed = true
            false
        }
    }

    fun remove(reason: String = "replaced") {
        if (removed) return
        removed = true
        log("Popup removed ($reason) +${PopupLog.since(addedAt)} ms, $draws draws, $vsyncs vsyncs")
        Choreographer.getInstance().removeFrameCallback(pump)
        mainHandler.removeCallbacks(checkSeen)
        mainHandler.removeCallbacks(expire)
        mainHandler.removeCallbacks(watchdog)
        if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnDrawListener(onDraw)
        view.removeOnAttachStateChangeListener(onAttach)
        if (presentationListening && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            presentation?.let { windowManager?.unregisterTrustedPresentationListener(it) }
            presentationListening = false
        }
        if (attached) {
            try {
                windowManager?.removeViewImmediate(view)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Overlay already detached", e)
            }
        }
        owner.destroy()
        onRemoved(this)
        onGone()
    }

    private fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        // Never take focus or swallow touches outside the card's own window.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP
        title = context.getString(R.string.inbox_otp_window_title)
    }
}
