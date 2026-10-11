package com.essage.app.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.conversation.SimChoice
import com.essage.app.essageApp
import com.essage.app.otp.OtpOverlay
import com.essage.app.ui.BackTopBar
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.telephony.SimCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenCatalog: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val store = app.settings
    val settings by store.settings.collectAsStateWithLifecycle()
    val spacing = EssageTheme.spacing

    // Both can change behind our back in system settings, so re-read them on every resume.
    var canOverlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var isDefault by remember { mutableStateOf(app.telephony.role.isDefault()) }
    var sims by remember { mutableStateOf(emptyList<SimCard>()) }
    LifecycleResumeEffect(Unit) {
        canOverlay = Settings.canDrawOverlays(context)
        isDefault = app.telephony.role.isDefault()
        sims = app.telephony.sims.active()
        onPauseOrDispose { }
    }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = app.telephony.role.isDefault()
    }
    val version = remember { versionName(context) }
    val navBars = WindowInsets.navigationBars.asPaddingValues()

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        BackTopBar(title = "Settings", onBack = onBack)
        LazyColumn(
            contentPadding = PaddingValues(
                start = spacing.l,
                end = spacing.l,
                top = spacing.l,
                bottom = spacing.xxxl + navBars.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(spacing.xl),
        ) {
            item {
                Section(1, "Appearance") {
                    Text("THEME", style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                        ThemeMode.entries.forEach { mode ->
                            Tag(
                                text = mode.name,
                                selected = settings.themeMode == mode,
                                onClick = { store.update { it.copy(themeMode = mode) } },
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SwitchRow(
                            title = "Wallpaper accent",
                            detail = "Take the accent color from your wallpaper",
                            checked = settings.dynamicColor,
                            onCheckedChange = { on -> store.update { it.copy(dynamicColor = on) } },
                        )
                    }
                }
            }
            item {
                Section(2, "One-time codes") {
                    SwitchRow(
                        title = "Code popup",
                        detail = "Show the code on top of any app the moment it arrives",
                        checked = settings.otpOverlay,
                        onCheckedChange = { on -> store.update { it.copy(otpOverlay = on) } },
                    )
                    if (settings.otpOverlay && !canOverlay) {
                        Text(
                            "THE POPUP NEEDS \"DISPLAY OVER OTHER APPS\". UNTIL THEN CODES ARRIVE AS NOTIFICATIONS.",
                            style = EssageTheme.typography.label,
                            color = EssageTheme.colors.accentText,
                        )
                        EssageButton(
                            text = "Allow popup",
                            style = EssageButtonStyle.Accent,
                            onClick = { openOverlaySettings(context) },
                        )
                    }
                    SwitchRow(
                        title = "Auto-copy codes",
                        detail = "Put every new code on the clipboard, hidden from its preview",
                        checked = settings.otpAutoCopy,
                        onCheckedChange = { on -> store.update { it.copy(otpAutoCopy = on) } },
                    )
                    SwitchRow(
                        title = "Hide codes on lock screen",
                        detail = "The notification shows only the sender until you unlock",
                        checked = settings.otpHideOnLockScreen,
                        onCheckedChange = { on -> store.update { it.copy(otpHideOnLockScreen = on) } },
                    )
                    if (canOverlay) {
                        EssageButton(
                            text = "Test popup",
                            style = EssageButtonStyle.Outline,
                            onClick = { OtpOverlay.show(context, "ESSAGE", "482913") },
                        )
                    }
                }
            }
            item {
                Section(3, "Messages") {
                    SwitchRow(
                        title = "Delivery reports",
                        detail = "Ask the carrier to confirm each text and MMS was delivered",
                        checked = settings.deliveryReports,
                        onCheckedChange = { on -> store.update { it.copy(deliveryReports = on) } },
                    )
                    SwitchRow(
                        title = "Auto-download MMS",
                        detail = "Fetch pictures and group messages as soon as they arrive",
                        checked = settings.autoDownloadMms,
                        onCheckedChange = { on -> store.update { it.copy(autoDownloadMms = on) } },
                    )
                    if (sims.size > 1) {
                        Text("DEFAULT SIM", style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
                        Text(
                            "For new threads. Replies stay on the SIM the thread already uses.",
                            style = EssageTheme.typography.caption,
                            color = EssageTheme.colors.contentMuted,
                        )
                        // A saved SIM that was removed falls back to the system choice.
                        val preferred = settings.preferredSubscriptionId.takeIf { id -> sims.any { it.subscriptionId == id } } ?: -1
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(spacing.s),
                            verticalArrangement = Arrangement.spacedBy(spacing.s),
                        ) {
                            Tag(
                                text = "System",
                                selected = preferred == -1,
                                onClick = { store.update { it.copy(preferredSubscriptionId = -1) } },
                            )
                            sims.forEach { sim ->
                                Tag(
                                    text = "${SimChoice.slotLabel(sim)} · ${sim.label}",
                                    selected = preferred == sim.subscriptionId,
                                    onClick = { store.update { it.copy(preferredSubscriptionId = sim.subscriptionId) } },
                                )
                            }
                        }
                    }
                }
            }
            item {
                Section(4, "Default app") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
                        Tag(text = if (isDefault) "Default" else "Not default", accent = isDefault)
                        Text(
                            if (isDefault) "Essage handles your texts." else "Another app handles your texts.",
                            style = EssageTheme.typography.body,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (!isDefault) {
                        EssageButton(
                            text = "Set as default",
                            style = EssageButtonStyle.Accent,
                            onClick = { roleLauncher.launch(app.telephony.role.requestIntent()) },
                        )
                    }
                }
            }
            item {
                Section(5, "About") {
                    LinkRow(title = "Design system", onClick = onOpenCatalog)
                    Text(
                        text = "ESSAGE $version",
                        style = EssageTheme.typography.mono,
                        color = EssageTheme.colors.contentMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(index: Int, title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m)) {
        SectionHeader(index = index, title = title)
        content()
    }
}

@Composable
private fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.m),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = EssageTheme.typography.bodyStrong)
            Text(detail, style = EssageTheme.typography.caption, color = EssageTheme.colors.contentMuted)
        }
        EssageSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun LinkRow(title: String, onClick: () -> Unit) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = EssageTheme.spacing.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = EssageTheme.typography.bodyStrong, modifier = Modifier.weight(1f))
            Glyph(GlyphType.Send)
        }
        Rule(thickness = EssageTheme.stroke.hairline, color = EssageTheme.colors.lineSubtle)
    }
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
    }
}

// BuildConfig is off by default in AGP 9, so ask the package manager.
private fun versionName(context: Context): String = try {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, 0)
    }
    info.versionName ?: "?"
} catch (e: PackageManager.NameNotFoundException) {
    "?"
}
