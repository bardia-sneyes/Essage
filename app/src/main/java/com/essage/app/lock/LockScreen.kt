package com.essage.app.lock

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.EssageApp
import com.essage.app.R
import com.essage.app.onboarding.LogoMark
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap

/**
 * Covers [content] while Essage is locked and asks for the fingerprint, face or screen lock as
 * soon as it shows. Recents get a blank card instead of a picture of the open thread (the
 * system's own switch on Android 13 and up, a secure window below that).
 *
 * [content] leaves the composition while locked, so dialogs, sheets and menus (their own
 * windows, which the cover can't hide) close with it. Its saved state is kept, so the open screen
 * and back stack come back after unlocking. If the phone has no screen lock any more the lock
 * could never be opened, so it is turned off.
 */
@Composable
fun LockGate(app: EssageApp, content: @Composable () -> Unit) {
    val locked by app.lock.locked.collectAsStateWithLifecycle()
    val settings by app.settings.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val reduced = EssageTheme.reducedMotion
    val prompt = stringResource(R.string.set_lock_unlock_prompt)

    DisposableEffect(settings.appLock, activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity?.setRecentsScreenshotEnabled(!settings.appLock)
        } else if (settings.appLock) {
            // No Recents switch before Android 13: a secure window gets a blank card instead.
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {}
    }

    // Locked with no screen lock left to open it: the lock would shut the user out for good.
    val stuck = remember(locked, settings.appLock) { locked && settings.appLock && !AppLock.isDeviceSecure(context) }
    val released = stringResource(R.string.set_lock_released)
    LaunchedEffect(stuck) {
        if (stuck) {
            app.settings.update { it.copy(appLock = false) }
            app.lock.unlock()
            Toast.makeText(context, released, Toast.LENGTH_LONG).show()
        }
    }

    // Typing carries on in a window the cover doesn't hide, so drop focus and the keyboard.
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(locked) {
        if (locked) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }

    val saveable = rememberSaveableStateHolder()
    Box(Modifier.fillMaxSize().background(EssageTheme.colors.background)) {
        if (!locked) saveable.SaveableStateProvider("content") { content() }
        AnimatedVisibility(
            visible = locked && !stuck,
            enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)),
            exit = fadeOut(EssageMotion.standard<Float>().orSnap(reduced)) + scaleOut(EssageMotion.standard<Float>().orSnap(reduced), targetScale = 1.04f),
        ) {
            LockScreen(onUnlock = { done -> app.lock.authenticate(context, prompt) { ok -> if (ok) app.lock.unlock(); done() } })
        }
    }
}

@Composable
internal fun LockScreen(onUnlock: (done: () -> Unit) -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val activity = LocalActivity.current
    var asking by remember { mutableStateOf(false) }
    fun ask() {
        if (asking) return
        asking = true
        onUnlock { asking = false }
    }
    // Ask once as the lock appears; after a cancel the Unlock button asks again.
    LaunchedEffect(Unit) { ask() }
    // Back leaves the app instead of slipping past the lock.
    BackHandler { activity?.moveTaskToBack(true) }
    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            // Swallows touches so nothing underneath reacts.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
    ) {
        AuroraBackground(Modifier.fillMaxSize(), intensity = 0.9f)
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = spacing.gutter, vertical = spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            LogoMark(size = 72.dp)
            Spacer(Modifier.height(spacing.xl))
            Text(
                text = stringResource(R.string.set_lock_title),
                style = type.headline,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = spacing.textInset)
                    .semantics { heading() },
            )
            Spacer(Modifier.height(spacing.s))
            Text(
                text = stringResource(R.string.set_lock_body),
                style = type.body,
                color = colors.contentMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = spacing.textInset),
            )
            Spacer(Modifier.weight(1f))
            EssageButton(
                text = stringResource(R.string.set_lock_unlock),
                onClick = ::ask,
                style = EssageButtonStyle.Accent,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
