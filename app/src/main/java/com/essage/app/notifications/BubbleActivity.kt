package com.essage.app.notifications

import com.essage.app.lock.LockGate
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.conversation.ConversationScreen
import com.essage.app.essageApp
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode

/**
 * One conversation inside a notification bubble (Android 11+, One UI floating bubbles).
 * Embedded and resizable, one document per thread (see the manifest), so each bubble keeps its
 * own task and state.
 */
class BubbleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val threadId = intent.getLongExtra(Notifier.EXTRA_THREAD_ID, -1L)
        if (threadId < 0) {
            finish()
            return
        }
        val app = essageApp
        setContent {
            val settings by app.settings.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            EssageTheme(darkTheme = dark, textScale = settings.textSize.scale) {
                LockGate(app) {
                    Box(Modifier.fillMaxSize().background(EssageTheme.colors.background)) {
                        BubbleConversation(threadId = threadId, onBack = ::finish)
                    }
                }
            }
        }
    }
}

/** The conversation screen as a bubble shows it: no shared-element hand-off, back collapses. */
@Composable
internal fun BubbleConversation(threadId: Long, onBack: () -> Unit) {
    ConversationScreen(
        threadId = threadId,
        addresses = emptyList(),
        initialDraft = null,
        withShared = false,
        onBack = onBack,
        inBubble = true,
    )
}
