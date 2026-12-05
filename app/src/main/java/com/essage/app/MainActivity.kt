package com.essage.app

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.essage.app.lock.LockGate
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    /** The latest Intent's target, consumed by the nav host once it is ready. */
    private var pendingLaunch by mutableStateOf<LaunchRequest?>(null)
    private var launchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After a configuration change the back stack already reflects the original Intent.
        if (savedInstanceState == null) resolveLaunch(intent)

        val app = essageApp
        if (app.canReadMessages()) {
            // The inbox starts loading (its saved copy first) off the main thread right away.
            app.appScope.launch { app.inbox }
            if (savedInstanceState == null) holdFirstFrameForInbox(app)
        }
        setContent {
            val settings by app.settings.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }

            // Status and navigation bar icons follow the in-app theme, not only the system one.
            DisposableEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }

            EssageTheme(darkTheme = dark, textScale = settings.textSize.scale) {
                LockGate(app) {
                    EssageRoot(
                        app = app,
                        launch = pendingLaunch,
                        // Only clear the request just handled, never a newer one that arrived meanwhile.
                        onLaunchHandled = { handled -> if (pendingLaunch === handled) pendingLaunch = null },
                    )
                }
            }
        }
    }

    /**
     * Keeps the launch screen up until the inbox can be drawn (its saved copy is read in a moment),
     * so the first frame is the inbox itself rather than an empty list. Never longer than
     * [FIRST_FRAME_WAIT_MILLIS].
     */
    private fun holdFirstFrameForInbox(app: EssageApp) {
        val start = SystemClock.uptimeMillis()
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val ready = app.inbox.lists.value != null || SystemClock.uptimeMillis() - start > FIRST_FRAME_WAIT_MILLIS
                    if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                    return ready
                }
            },
        )
    }

    /**
     * Reads the Intent's target off the main thread: looking up a shared item's type calls the
     * sender's provider, which can be slow. A newer Intent replaces one still being read.
     */
    private fun resolveLaunch(intent: Intent) {
        launchJob?.cancel()
        launchJob = lifecycleScope.launch {
            pendingLaunch = withContext(Dispatchers.IO) { LaunchRequest.from(intent, packageName, ::typeOf) }
        }
    }

    /** A sender's provider can throw anything; fall back to the Intent's own type then. */
    private fun typeOf(uri: Uri): String? = try {
        contentResolver.getType(uri)
    } catch (e: RuntimeException) {
        null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        resolveLaunch(intent)
    }
}

/** The longest the launch screen waits for the inbox before drawing whatever is there. */
private const val FIRST_FRAME_WAIT_MILLIS = 1_000L
