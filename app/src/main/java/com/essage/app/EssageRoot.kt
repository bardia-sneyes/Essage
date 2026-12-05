package com.essage.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.essage.app.onboarding.OnboardingScreen
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme

/** Gate: onboarding until Essage holds the SMS role, then the app proper. */
@Composable
fun EssageRoot(
    app: EssageApp,
    launch: LaunchRequest?,
    onLaunchHandled: (LaunchRequest) -> Unit,
) {
    val context = LocalContext.current
    val role = app.telephony.role
    var isDefault by remember { mutableStateOf(role.isDefault()) }
    var roleAsked by rememberSaveable { mutableStateOf(false) }
    var permissionsAsked by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        isDefault = role.isDefault()
        // Back from the role or permission dialogs (or Settings): the inbox may read more now.
        app.inbox.refresh()
        onPauseOrDispose { }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        // Each feature re-checks its own permission when used; the inbox looks up names again.
        app.inbox.refresh()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        roleAsked = true
        isDefault = role.isDefault()
    }

    LaunchedEffect(isDefault) {
        if (isDefault && !permissionsAsked) {
            permissionsAsked = true
            val missing = missingPermissions(context)
            if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
        }
    }

    AnimatedContent(
        targetState = isDefault,
        transitionSpec = { fadeIn(EssageMotion.crossfade()).togetherWith(fadeOut(EssageMotion.crossfade())) },
        modifier = Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
        label = "root",
    ) { ready ->
        Box(Modifier.fillMaxSize()) {
            if (ready) {
                EssageNavHost(app = app, launch = launch, onLaunchHandled = onLaunchHandled)
            } else {
                OnboardingScreen(
                    askedBefore = roleAsked,
                    onMakeDefault = { roleLauncher.launch(role.requestIntent()) },
                )
            }
        }
    }
}

private fun missingPermissions(context: Context): List<String> {
    val wanted = buildList {
        add(Manifest.permission.READ_CONTACTS)
        // SIM list for dual-SIM sending, and our own number so group MMS replies leave it out.
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_PHONE_NUMBERS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return wanted.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
}
