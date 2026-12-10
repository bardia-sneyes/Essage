package com.essage.app

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.essage.app.onboarding.SetupFlow
import com.essage.app.onboarding.SetupMode
import com.essage.app.ui.EssageDialog
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme

/** Gate: the setup tour on first launch and whenever Essage lacks the SMS role, then the app proper. */
@Composable
fun EssageRoot(
    app: EssageApp,
    launch: LaunchRequest?,
    onLaunchHandled: (LaunchRequest) -> Unit,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val role = app.telephony.role
    var isDefault by remember { mutableStateOf(role.isDefault()) }
    var permissionsAsked by rememberSaveable { mutableStateOf(false) }
    // The setup tour runs once, in front of everything; it stays up until the user leaves it,
    // so becoming the default app on its last page plays the finale instead of cutting away.
    var touring by rememberSaveable { mutableStateOf(!app.settings.current.setupSeen) }
    val inSetup = touring || !isDefault

    // What the user has switched off, checked again each time they come back (from the system's
    // dialogs or from Settings), and the notices they have already dismissed.
    val notices = remember { context.getSharedPreferences(STARTUP_FLAGS, Context.MODE_PRIVATE) }
    var notificationsOn by remember { mutableStateOf(true) }
    var contactsGranted by remember { mutableStateOf(true) }
    var dismissed by remember { mutableStateOf(dismissedNotices(notices)) }
    var contactsKnown by remember { mutableStateOf<Boolean?>(null) }
    // The system's own permission dialog is up: ours would sit on top of it.
    var asking by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        isDefault = role.isDefault()
        notificationsOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val contacts = isGranted(context, Manifest.permission.READ_CONTACTS)
        // Granted or revoked while we were away (Settings): names are looked up again.
        if (contactsKnown != null && contactsKnown != contacts) app.telephony.repository.onContactsPermissionChanged()
        contactsKnown = contacts
        contactsGranted = contacts
        // A notice comes back for a permission that was on and is off again.
        val stillMissing = setOfNotNull(
            PermissionNotice.Notifications.takeUnless { notificationsOn },
            PermissionNotice.Contacts.takeUnless { contacts },
        )
        if (!dismissed.all { it in stillMissing }) {
            dismissed = dismissed.filterTo(HashSet()) { it in stillMissing }
            saveDismissed(notices, dismissed)
        }
        // Back from the role or permission dialogs (or Settings): the inbox may read more now.
        app.inbox.refresh()
        onPauseOrDispose { }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        asking = false
        if (Manifest.permission.READ_CONTACTS in results) {
            contactsKnown = results[Manifest.permission.READ_CONTACTS] == true
            app.telephony.repository.onContactsPermissionChanged()
        }
        // Each feature re-checks its own permission when used; the inbox looks up names again.
        app.inbox.refresh()
    }

    // The permission dialogs wait for the tour to end, so they don't land on top of it.
    LaunchedEffect(isDefault, inSetup) {
        if (isDefault && !inSetup && !permissionsAsked) {
            permissionsAsked = true
            val missing = missingPermissions(context)
            if (missing.isNotEmpty()) {
                asking = true
                permissionLauncher.launch(missing.toTypedArray())
            }
        }
    }

    AnimatedContent(
        targetState = inSetup,
        transitionSpec = {
            (fadeIn(EssageMotion.crossfade()) + scaleIn(EssageMotion.transition(), initialScale = 0.96f))
                .togetherWith(fadeOut(EssageMotion.crossfade()) + scaleOut(EssageMotion.transition(), targetScale = 1.04f))
        },
        modifier = Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
        label = "root",
    ) { setup ->
        Box(Modifier.fillMaxSize()) {
            if (!setup) {
                EssageNavHost(app = app, launch = launch, onLaunchHandled = onLaunchHandled)
            } else {
                SetupFlow(
                    // Seen before and only the role is missing (another app took it): just that page.
                    mode = if (touring) SetupMode.FirstRun else SetupMode.DefaultOnly,
                    onDone = { touring = false },
                    onDefaultChanged = { isDefault = it },
                )
            }
        }
    }

    val notice = if (isDefault && !inSetup && permissionsAsked && !asking) PermissionNotice.next(notificationsOn, contactsGranted, dismissed) else null
    if (notice != null) {
        val dismiss = {
            dismissed = dismissed + notice
            saveDismissed(notices, dismissed)
        }
        when (notice) {
            PermissionNotice.Notifications -> EssageDialog(
                title = stringResource(R.string.shell_notifications_off_title),
                message = stringResource(R.string.shell_notifications_off_message),
                onDismiss = dismiss,
            ) {
                EssageButton(text = stringResource(R.string.shell_not_now), onClick = dismiss, style = EssageButtonStyle.Outline)
                EssageButton(
                    text = stringResource(R.string.shell_notification_settings),
                    onClick = {
                        dismiss()
                        startSettings(
                            context,
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                )
            }
            PermissionNotice.Contacts -> {
                // The system asks again only after a refusal it still allows a second ask for;
                // after that, the app's settings page is the only way.
                val canAsk = activity != null &&
                    ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_CONTACTS)
                EssageDialog(
                    title = stringResource(R.string.shell_contacts_off_title),
                    message = stringResource(R.string.shell_contacts_off_message),
                    onDismiss = dismiss,
                ) {
                    EssageButton(text = stringResource(R.string.shell_not_now), onClick = dismiss, style = EssageButtonStyle.Outline)
                    EssageButton(
                        text = stringResource(if (canAsk) R.string.shell_allow_contacts else R.string.shell_app_settings),
                        onClick = {
                            dismiss()
                            if (canAsk) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS))
                            } else {
                                startSettings(
                                    context,
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun startSettings(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w("EssageRoot", "No settings screen for $intent", e)
    }
}

private const val DISMISSED_NOTICES = "dismissed_notices"

private fun dismissedNotices(prefs: SharedPreferences): Set<PermissionNotice> =
    prefs.getStringSet(DISMISSED_NOTICES, emptySet()).orEmpty().mapNotNull { name ->
        PermissionNotice.entries.firstOrNull { it.name == name }
    }.toSet()

private fun saveDismissed(prefs: SharedPreferences, notices: Set<PermissionNotice>) {
    prefs.edit().putStringSet(DISMISSED_NOTICES, notices.mapTo(HashSet()) { it.name }).apply()
}

private fun isGranted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private fun missingPermissions(context: Context): List<String> {
    val wanted = buildList {
        add(Manifest.permission.READ_CONTACTS)
        // SIM list for dual-SIM sending, and our own number so group MMS replies leave it out.
        add(Manifest.permission.READ_PHONE_STATE)
        add(Manifest.permission.READ_PHONE_NUMBERS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
    }
    return wanted.filter { !isGranted(context, it) }
}
