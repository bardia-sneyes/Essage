package com.essage.app.otp

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.ContextThemeWrapper
import android.view.WindowManager
import androidx.annotation.MainThread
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
    ): Boolean {
        val app = context.applicationContext
        if (!Settings.canDrawOverlays(app)) return false
        current?.remove()
        val window = OverlayWindow(app, sender, code, alreadyCopied, address, body) { removed ->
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
        current?.remove()
    }
}

private class OverlayWindow(
    private val context: Context,
    private val sender: String,
    private val code: String,
    private val alreadyCopied: Boolean,
    private val address: String?,
    private val body: String?,
    private val onRemoved: (OverlayWindow) -> Unit,
) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val owner = OverlayOwner()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val view = ComposeView(ContextThemeWrapper(context, R.style.Theme_Essage))
    private var attached = false
    private var removed = false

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
                    onDismissed = { mainHandler.post { remove() } },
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
            windowManager.addView(view, layoutParams())
            attached = true
            owner.resume()
            true
        } catch (e: RuntimeException) {
            // BadTokenException / SecurityException when the permission was revoked meanwhile.
            Log.w("OtpOverlay", "Could not add overlay window", e)
            owner.destroy()
            removed = true
            false
        }
    }

    fun remove() {
        if (removed) return
        removed = true
        if (attached) {
            try {
                windowManager?.removeViewImmediate(view)
            } catch (e: IllegalArgumentException) {
                Log.w("OtpOverlay", "Overlay already detached", e)
            }
        }
        owner.destroy()
        onRemoved(this)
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
