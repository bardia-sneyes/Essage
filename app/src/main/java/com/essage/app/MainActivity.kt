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
import com.essage.app.lock.LockGate
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** The latest Intent's target, consumed by the nav host once it is ready. */
    private var pendingLaunch by mutableStateOf<LaunchRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // After a configuration change the back stack already reflects the original Intent.
        if (savedInstanceState == null) pendingLaunch = LaunchRequest.from(intent, ::typeOf)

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
                        onLaunchHandled = { pendingLaunch = null },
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

    private fun typeOf(uri: Uri): String? = try {
        contentResolver.getType(uri)
    } catch (e: SecurityException) {
        null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingLaunch = LaunchRequest.from(intent, ::typeOf)
    }
}

/** The longest the launch screen waits for the inbox before drawing whatever is there. */
private const val FIRST_FRAME_WAIT_MILLIS = 1_000L
