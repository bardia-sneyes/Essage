package com.essage.app.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.conversation.SimChoice
import com.essage.app.essageApp
import com.essage.app.otp.OtpOverlay
import com.essage.app.lock.AppLock
import com.essage.app.ui.CardLabel
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphIcon
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.CardRow
import com.essage.app.ui.CardRowTextStart
import com.essage.app.ui.Chevron
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.NoticeCard
import com.essage.app.ui.Stagger
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.telephony.SimCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenScheduled: () -> Unit,
    /** Opens the spam filter lists; the row stays hidden until this is wired up. */
    onOpenSpamFilters: (() -> Unit)? = null,
    /** Opens the starred messages; the row stays hidden until this is wired up. */
    onOpenStarred: (() -> Unit)? = null,
    /** Opens Settings > Agents; the section stays hidden until this is wired up. */
    onOpenAgents: (() -> Unit)? = null,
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
    val canLock = remember { AppLock.canLock(context) }
    var language by remember { mutableStateOf(AppLanguage.current(context)) }

    SettingsContent(
        settings = settings,
        canOverlay = canOverlay,
        isDefault = isDefault,
        sims = sims,
        version = version,
        onUpdate = store::update,
        onBack = onBack,
        onOpenBlocked = onOpenBlocked,
        onOpenScheduled = onOpenScheduled,
        onOpenSpamFilters = onOpenSpamFilters,
        onOpenStarred = onOpenStarred,
        onOpenAgents = onOpenAgents,
        onAllowOverlay = { openOverlaySettings(context) },
        onTestPopup = { OtpOverlay.show(context, "Essage", "482913") },
        onMakeDefault = { roleLauncher.launch(app.telephony.role.requestIntent()) },
        canLock = canLock,
        language = language.takeIf { AppLanguage.supported },
        onLanguageChange = { choice ->
            language = choice
            AppLanguage.apply(context, choice)
        },
        onAppLockChange = { on ->
            // Proves the lock works (and that it's the owner) before turning it on or off.
            app.lock.authenticate(context, if (on) "Turn on app lock" else "Turn off app lock") { ok ->
                if (ok) store.update { it.copy(appLock = on) }
            }
        },
        backupSection = {
            BackupSection(
                controller = app.backup,
                includeMedia = settings.backupIncludeMedia,
                onIncludeMediaChange = { on -> store.update { it.copy(backupIncludeMedia = on) } },
            )
        },
    )
}

/** Every settings section, drawn from [settings] and what the system reports. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsContent(
    settings: AppSettings,
    canOverlay: Boolean,
    isDefault: Boolean,
    sims: List<SimCard>,
    version: String,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenScheduled: () -> Unit,
    onAllowOverlay: () -> Unit,
    onTestPopup: () -> Unit,
    onMakeDefault: () -> Unit,
    backupSection: @Composable () -> Unit,
    /** Spam filter lists: a row in "Privacy & later", shown once a screen is wired up. */
    onOpenSpamFilters: (() -> Unit)? = null,
    /** Starred messages: a row in "Messages", shown once a screen is wired up. */
    onOpenStarred: (() -> Unit)? = null,
    /** Agents: their own section, shown once a screen is wired up. */
    onOpenAgents: (() -> Unit)? = null,
    /** The phone has a screen lock, so app lock can be turned on. */
    canLock: Boolean = true,
    onAppLockChange: (Boolean) -> Unit = { on -> onUpdate { it.copy(appLock = on) } },
    /** Essage's own language; null hides the row (before Android 13). */
    language: AppLanguage? = null,
    onLanguageChange: (AppLanguage) -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    var confirmOld by remember { mutableStateOf<OldMessagesAutoDelete?>(null) }
    confirmOld?.let { choice ->
        ConfirmDialog(
            title = "Delete messages older than ${oldMessagesLabel(choice).lowercase()}?",
            message = "Essage removes them from this phone now and keeps doing so. Starred messages and pinned conversations stay.",
            confirmLabel = "Delete",
            onConfirm = {
                confirmOld = null
                onUpdate { it.copy(oldMessagesAutoDelete = choice) }
            },
            onDismiss = { confirmOld = null },
        )
    }
    LargeTitleScaffold(title = "Settings", onBack = onBack) { stagger ->
        item(key = "appearance") {
            Section("Appearance", stagger, 1) {
                GroupCard {
                    CardRow(
                        title = "Theme",
                        subtitle = "Follow the system, or keep Essage light or dark",
                        leading = { IconTile(GlyphType.Sparkle, hue = 0f) },
                    )
                    Row(
                        Modifier.padding(start = CardRowTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding),
                        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            Tag(
                                text = themeLabel(mode),
                                selected = settings.themeMode == mode,
                                onClick = { onUpdate { it.copy(themeMode = mode) } },
                            )
                        }
                    }
                    CardRow(
                        title = "Text size",
                        subtitle = "On top of your phone's font size, everywhere in Essage",
                        leading = { IconTile(GlyphType.Compose, hue = 0.2f) },
                        divider = true,
                    )
                    FlowRow(
                        Modifier.padding(start = CardRowTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding),
                        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                        verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                    ) {
                        TextSize.entries.forEach { step ->
                            Tag(
                                text = textSizeLabel(step),
                                selected = settings.textSize == step,
                                onClick = { onUpdate { it.copy(textSize = step) } },
                            )
                        }
                    }
                    TextSizePreview(Modifier.padding(start = spacing.cardPadding, end = spacing.cardPadding, bottom = spacing.cardPadding))
                    if (language != null) {
                        ChoiceCardRow(
                            title = "Language",
                            detail = "Essage's own language, whatever the phone uses",
                            glyph = GlyphType.Compose,
                            hue = 0.3f,
                            options = AppLanguage.entries.map { it to languageLabel(it) },
                            selected = language,
                            onSelect = onLanguageChange,
                            divider = true,
                        )
                    }
                }
            }
        }
        item(key = "codes") {
            Section("One-time codes", stagger, 2) {
                if (settings.otpOverlay && !canOverlay) {
                    NoticeCard(
                        text = "The code popup needs “Display over other apps”. Until you allow it, codes arrive as notifications.",
                        glyph = GlyphType.Sparkle,
                        modifier = Modifier.padding(bottom = spacing.m),
                    ) {
                        EssageButton(
                            text = "Allow popup",
                            style = EssageButtonStyle.Accent,
                            onClick = onAllowOverlay,
                        )
                    }
                }
                GroupCard {
                    SwitchCardRow(
                        title = "Code popup",
                        detail = "Show the code on top of any app the moment it arrives",
                        glyph = GlyphType.Sparkle,
                        hue = 0.3f,
                        checked = settings.otpOverlay,
                        onCheckedChange = { on -> onUpdate { it.copy(otpOverlay = on) } },
                    )
                    SwitchCardRow(
                        title = "Auto-copy codes",
                        detail = "Put every new code on the clipboard, hidden from its preview",
                        glyph = GlyphType.Copy,
                        hue = 0.4f,
                        checked = settings.otpAutoCopy,
                        onCheckedChange = { on -> onUpdate { it.copy(otpAutoCopy = on) } },
                        divider = true,
                    )
                    SwitchCardRow(
                        title = "Hide codes on lock screen",
                        detail = "The notification shows only the sender until you unlock",
                        glyph = GlyphType.Mute,
                        hue = 0.5f,
                        checked = settings.otpHideOnLockScreen,
                        onCheckedChange = { on -> onUpdate { it.copy(otpHideOnLockScreen = on) } },
                        divider = true,
                    )
                    ChoiceCardRow(
                        title = "Clear clipboard after copying",
                        detail = "Wipes the code, if it is still the last thing you copied",
                        glyph = GlyphType.Clock,
                        hue = 0.55f,
                        options = ClipboardClear.entries.map { it to clipboardClearLabel(it) },
                        selected = settings.otpClearClipboard,
                        onSelect = { choice -> onUpdate { it.copy(otpClearClipboard = choice) } },
                        divider = true,
                    )
                    ChoiceCardRow(
                        title = "Delete old codes",
                        detail = "Removes code messages from your phone once they are this old",
                        glyph = GlyphType.Trash,
                        hue = 0.65f,
                        options = CodeAutoDelete.entries.map { it to codeAutoDeleteLabel(it) },
                        selected = settings.otpAutoDelete,
                        onSelect = { choice -> onUpdate { it.copy(otpAutoDelete = choice) } },
                        divider = true,
                    )
                    SwitchCardRow(
                        title = "Keep codes out of the inbox",
                        detail = "Code threads leave All but stay under Codes",
                        glyph = GlyphType.Archive,
                        hue = 0.7f,
                        checked = settings.otpHideFromInbox,
                        onCheckedChange = { on -> onUpdate { it.copy(otpHideFromInbox = on) } },
                        divider = true,
                    )
                    if (canOverlay) {
                        CardRow(
                            title = "Test popup",
                            subtitle = "Show a sample code now",
                            leading = { IconTile(GlyphType.Check, hue = 0.6f) },
                            trailing = { Chevron() },
                            onClick = onTestPopup,
                            divider = true,
                        )
                    }
                }
            }
        }
        item(key = "messages") {
            Section("Messages", stagger, 3) {
                GroupCard {
                    SwitchCardRow(
                        title = "Delivery reports",
                        detail = "Ask the carrier to confirm each text and MMS was delivered",
                        glyph = GlyphType.Read,
                        hue = 0.1f,
                        checked = settings.deliveryReports,
                        onCheckedChange = { on -> onUpdate { it.copy(deliveryReports = on) } },
                    )
                    SwitchCardRow(
                        title = "Auto-download MMS",
                        detail = "Fetch pictures and group messages as soon as they arrive",
                        glyph = GlyphType.Image,
                        hue = 0.25f,
                        checked = settings.autoDownloadMms,
                        onCheckedChange = { on -> onUpdate { it.copy(autoDownloadMms = on) } },
                        divider = true,
                    )
                    ChoiceCardRow(
                        title = "Link previews",
                        detail = "A card with the page's title and picture under a link. Never for spam.",
                        glyph = GlyphType.Image,
                        hue = 0.28f,
                        options = LinkPreviews.entries.map { it to linkPreviewsLabel(it) },
                        selected = settings.linkPreviews,
                        onSelect = { choice -> onUpdate { it.copy(linkPreviews = choice) } },
                        divider = true,
                    )
                    if (onOpenStarred != null) {
                        CardRow(
                            title = "Starred messages",
                            subtitle = "Texts you starred to keep at hand",
                            leading = { IconTile(GlyphType.Sparkle, hue = 0.3f) },
                            trailing = { Chevron() },
                            onClick = onOpenStarred,
                            divider = true,
                        )
                    }
                    if (sims.size > 1) {
                        CardRow(
                            title = "Default SIM",
                            subtitle = "For new threads. Replies stay on the SIM the thread already uses.",
                            leading = { IconTile(GlyphType.Send, hue = 0.4f) },
                            divider = true,
                        )
                        // A saved SIM that was removed falls back to the system choice.
                        val preferred = settings.preferredSubscriptionId.takeIf { id -> sims.any { it.subscriptionId == id } } ?: -1
                        FlowRow(
                            Modifier.padding(start = CardRowTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding),
                            horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                            verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                        ) {
                            Tag(
                                text = "System",
                                selected = preferred == -1,
                                onClick = { onUpdate { it.copy(preferredSubscriptionId = -1) } },
                            )
                            sims.forEach { sim ->
                                Tag(
                                    text = "${SimChoice.slotLabel(sim)} · ${sim.label}",
                                    selected = preferred == sim.subscriptionId,
                                    onClick = { onUpdate { it.copy(preferredSubscriptionId = sim.subscriptionId) } },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (onOpenAgents != null) {
            item(key = "agents") {
                Section("Agents", stagger, 3) {
                    GroupCard {
                        CardRow(
                            title = "Your agents",
                            subtitle = "Chat with agents on your own computers, over Tailscale",
                            leading = { IconTile(GlyphType.Terminal, hue = 0.45f) },
                            trailing = { Chevron() },
                            onClick = onOpenAgents,
                        )
                    }
                }
            }
        }
        item(key = "security") {
            Section("Lock & notifications", stagger, 4) {
                GroupCard {
                    CardRow(
                        title = "App lock",
                        subtitle = if (canLock || settings.appLock) {
                            "Fingerprint, face or screen lock to open Essage. Codes still pop up."
                        } else {
                            "Set a screen lock on your phone first"
                        },
                        leading = { IconTile(hue = 0.15f) { size, tint -> MessageGlyphIcon(MessageGlyph.Lock, size = size, color = tint) } },
                        trailing = {
                            EssageSwitch(
                                checked = settings.appLock,
                                onCheckedChange = onAppLockChange,
                                enabled = canLock || settings.appLock,
                            )
                        },
                    )
                    if (settings.appLock) {
                        ChoiceCardRow(
                            title = "Lock again after",
                            detail = "How long Essage can be away before it asks again",
                            glyph = GlyphType.Clock,
                            hue = 0.2f,
                            options = LockAfter.entries.map { it to lockAfterLabel(it) },
                            selected = settings.lockAfter,
                            onSelect = { choice -> onUpdate { it.copy(lockAfter = choice) } },
                            divider = true,
                        )
                    }
                    ChoiceCardRow(
                        title = "Message text in notifications",
                        detail = "Hidden text reads “New message” until you open Essage",
                        glyph = GlyphType.Mute,
                        hue = 0.25f,
                        options = NotificationPreview.entries.map { it to notificationPreviewLabel(it) },
                        selected = settings.notificationPreview,
                        onSelect = { choice -> onUpdate { it.copy(notificationPreview = choice) } },
                        divider = true,
                    )
                }
            }
        }
        item(key = "cleanup") {
            Section("Clean up", stagger, 4) {
                GroupCard {
                    ChoiceCardRow(
                        title = "Delete spam",
                        detail = "Removes texts judged spam once they are this old",
                        glyph = GlyphType.Block,
                        hue = 0.35f,
                        options = SpamAutoDelete.entries.map { it to spamAutoDeleteLabel(it) },
                        selected = settings.spamAutoDelete,
                        onSelect = { choice -> onUpdate { it.copy(spamAutoDelete = choice) } },
                    )
                    ChoiceCardRow(
                        title = "Delete old messages",
                        detail = "Every message older than this. Starred messages and pinned conversations stay.",
                        glyph = GlyphType.Trash,
                        hue = 0.45f,
                        options = OldMessagesAutoDelete.entries.map { it to oldMessagesLabel(it) },
                        selected = settings.oldMessagesAutoDelete,
                        onSelect = { choice ->
                            if (choice == OldMessagesAutoDelete.Off) onUpdate { it.copy(oldMessagesAutoDelete = choice) } else confirmOld = choice
                        },
                        divider = true,
                    )
                }
            }
        }
        item(key = "privacy") {
            Section("Privacy & later", stagger, 4) {
                GroupCard {
                    CardRow(
                        title = "Blocked numbers",
                        subtitle = "Senders whose texts never reach you",
                        leading = { IconTile(GlyphType.Block) },
                        trailing = { Chevron() },
                        onClick = onOpenBlocked,
                    )
                    if (onOpenSpamFilters != null) {
                        CardRow(
                            title = "Spam filters",
                            subtitle = "Lists that decide what counts as spam",
                            leading = { IconTile(GlyphType.Block, hue = 0.3f) },
                            trailing = { Chevron() },
                            onClick = onOpenSpamFilters,
                            divider = true,
                        )
                    }
                    CardRow(
                        title = "Scheduled messages",
                        subtitle = "Texts waiting to go out",
                        leading = { IconTile(GlyphType.Clock, hue = 0.55f) },
                        trailing = { Chevron() },
                        onClick = onOpenScheduled,
                        divider = true,
                    )
                }
            }
        }
        item(key = "backup") {
            Section("Backup & restore", stagger, 5) {
                GroupCard { Box(Modifier.padding(spacing.cardPadding)) { backupSection() } }
            }
        }
        item(key = "default") {
            Section("Default app", stagger, 6) {
                GroupCard {
                    CardRow(
                        title = if (isDefault) "Essage is your SMS app" else "Essage isn't your SMS app",
                        subtitle = if (isDefault) "It sends and receives your texts" else "Another app handles your texts for now",
                        leading = { IconTile(if (isDefault) GlyphType.Check else GlyphType.Compose, hue = 0.7f) },
                        trailing = { Tag(text = if (isDefault) "Default" else "Not default", accent = isDefault) },
                    )
                    if (!isDefault) {
                        EssageButton(
                            text = "Set as default",
                            style = EssageButtonStyle.Accent,
                            onClick = onMakeDefault,
                            modifier = Modifier.padding(start = CardRowTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding),
                        )
                    }
                }
            }
        }
        item(key = "version") {
            Text(
                text = "Essage $version",
                style = EssageTheme.typography.caption,
                color = EssageTheme.colors.contentMuted,
                textAlign = TextAlign.Center,
                modifier = with(stagger) { Modifier.enter("version", 7) }
                    .fillMaxWidth()
                    .padding(horizontal = spacing.gutter)
                    .padding(top = spacing.l),
            )
        }
    }
}

@Composable
private fun Section(title: String, stagger: Stagger, index: Int, content: @Composable () -> Unit) {
    Column(
        with(stagger) { Modifier.enter(title, index) }.padding(horizontal = EssageTheme.spacing.gutter),
    ) {
        CardLabel(title)
        content()
    }
}

/** A card row with a switch at its end; the switch is the control, the row explains it. */
@Composable
private fun SwitchCardRow(
    title: String,
    detail: String,
    glyph: GlyphType,
    hue: Float,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean = false,
) {
    CardRow(
        title = title,
        subtitle = detail,
        leading = { IconTile(glyph, hue = hue) },
        trailing = { EssageSwitch(checked = checked, onCheckedChange = onCheckedChange) },
        divider = divider,
    )
}

/** A card row whose choices sit under it as pills, like the theme picker. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceCardRow(
    title: String,
    detail: String,
    glyph: GlyphType,
    hue: Float,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    divider: Boolean = false,
) {
    val spacing = EssageTheme.spacing
    CardRow(
        title = title,
        subtitle = detail,
        leading = { IconTile(glyph, hue = hue) },
        divider = divider,
    )
    FlowRow(
        Modifier.padding(start = CardRowTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding),
        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
        verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
    ) {
        options.forEach { (value, label) ->
            Tag(text = label, selected = value == selected, onClick = { onSelect(value) })
        }
    }
}

internal fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.System -> "System"
    ThemeMode.Light -> "Light"
    ThemeMode.Dark -> "Dark"
}

internal fun textSizeLabel(step: TextSize): String = when (step) {
    TextSize.Small -> "Small"
    TextSize.Default -> "Default"
    TextSize.Large -> "Large"
}

internal fun clipboardClearLabel(value: ClipboardClear): String = when (value) {
    ClipboardClear.Off -> "Off"
    ClipboardClear.OneMinute -> "1 minute"
    ClipboardClear.FiveMinutes -> "5 minutes"
}

internal fun codeAutoDeleteLabel(value: CodeAutoDelete): String = when (value) {
    CodeAutoDelete.Off -> "Off"
    CodeAutoDelete.FifteenMinutes -> "15 minutes"
    CodeAutoDelete.OneHour -> "1 hour"
    CodeAutoDelete.TwentyFourHours -> "24 hours"
    CodeAutoDelete.SevenDays -> "7 days"
    CodeAutoDelete.ThirtyDays -> "30 days"
}

/** Each language by its own name, so it can be found whatever the current one is. */
internal fun languageLabel(value: AppLanguage): String = when (value) {
    AppLanguage.System -> "System"
    AppLanguage.English -> "English"
    AppLanguage.Persian -> "فارسی"
}

internal fun spamAutoDeleteLabel(value: SpamAutoDelete): String = when (value) {
    SpamAutoDelete.Off -> "Off"
    SpamAutoDelete.SevenDays -> "7 days"
    SpamAutoDelete.ThirtyDays -> "30 days"
}

internal fun oldMessagesLabel(value: OldMessagesAutoDelete): String = when (value) {
    OldMessagesAutoDelete.Off -> "Off"
    OldMessagesAutoDelete.SixMonths -> "6 months"
    OldMessagesAutoDelete.OneYear -> "1 year"
    OldMessagesAutoDelete.TwoYears -> "2 years"
}

internal fun lockAfterLabel(value: LockAfter): String = when (value) {
    LockAfter.Immediately -> "Right away"
    LockAfter.OneMinute -> "1 minute"
    LockAfter.FiveMinutes -> "5 minutes"
    LockAfter.FifteenMinutes -> "15 minutes"
}

internal fun notificationPreviewLabel(value: NotificationPreview): String = when (value) {
    NotificationPreview.Show -> "Show"
    NotificationPreview.HideOnLockScreen -> "Hide on lock screen"
    NotificationPreview.Hide -> "Always hide"
}

internal fun linkPreviewsLabel(value: LinkPreviews): String = when (value) {
    LinkPreviews.On -> "On"
    LinkPreviews.WifiOnly -> "Wi-Fi only"
    LinkPreviews.Off -> "Off"
}

private fun openOverlaySettings(context: Context) {
    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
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
