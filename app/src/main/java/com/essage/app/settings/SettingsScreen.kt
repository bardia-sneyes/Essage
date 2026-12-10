package com.essage.app.settings

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.pm.PackageInfoCompat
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.essage.app.otp.PopupLog
import com.essage.app.onboarding.SetupCard
import com.essage.app.onboarding.SetupStep
import com.essage.app.onboarding.pendingSetupSteps
import com.essage.app.onboarding.openBatterySettings
import com.essage.app.onboarding.openOverlaySettings
import com.essage.app.util.copyPlain
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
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
import com.essage.core.telephony.DefaultSmsRole
import com.essage.core.telephony.SimCard
import com.essage.core.telephony.SimCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** Opens the setup tour at the first step left; the card stays hidden until this is wired up. */
    onOpenSetup: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val store = app.settings
    val settings by store.settings.collectAsStateWithLifecycle()
    val spacing = EssageTheme.spacing

    // All of this can change behind our back in system settings, so it is re-read on every resume.
    // The reads are binder calls (app ops, power, roles, subscriptions), so they run off the main
    // thread; until the first one lands the optimistic values keep the warnings hidden.
    var system by remember { mutableStateOf(SystemState()) }
    val scope = rememberCoroutineScope()
    val role = app.telephony.role
    LifecycleResumeEffect(Unit) {
        val job = scope.launch { system = withContext(Dispatchers.IO) { readSystem(context, app.telephony.role, app.telephony.sims) } }
        onPauseOrDispose { job.cancel() }
    }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        scope.launch { system = system.copy(isDefault = withContext(Dispatchers.IO) { role.isDefault() }) }
    }
    val version by produceState("") { value = withContext(Dispatchers.IO) { versionName(context) } }
    val canLock by produceState(true) { value = withContext(Dispatchers.IO) { AppLock.canLock(context) } }
    var language by remember { mutableStateOf<AppLanguage?>(null) }
    LaunchedEffect(Unit) { language = withContext(Dispatchers.IO) { AppLanguage.current(context) } }
    val popupLogCopied = stringResource(R.string.set_popup_log_copied)
    val cantMakeDefault = stringResource(R.string.set_cant_make_default)
    val lockOnTitle = stringResource(R.string.set_lock_turn_on)
    val lockOffTitle = stringResource(R.string.set_lock_turn_off)

    SettingsContent(
        settings = settings,
        canOverlay = system.canOverlay,
        batteryUnrestricted = system.unrestricted,
        isDefault = system.isDefault,
        sims = system.sims,
        version = version,
        onUpdate = store::update,
        onBack = onBack,
        onOpenBlocked = onOpenBlocked,
        onOpenScheduled = onOpenScheduled,
        onOpenSpamFilters = onOpenSpamFilters,
        onOpenStarred = onOpenStarred,
        onAllowOverlay = { openOverlaySettings(context) },
        onAllowBattery = { openBatterySettings(context) },
        onCopyPopupLog = {
            copyPlain(context, PopupLog.text(context), "popup log")
            Toast.makeText(context, popupLogCopied, Toast.LENGTH_SHORT).show()
        },
        onTestPopup = { OtpOverlay.show(context, "Essage", "482913") },
        setupPending = if (onOpenSetup != null && settings.setupSeen && !settings.setupCardDismissed) {
            pendingSetupSteps(settings.otpOverlay, system.canOverlay, settings.setupSpamChosen)
        } else {
            emptyList()
        },
        onOpenSetup = onOpenSetup ?: {},
        onDismissSetup = { store.update { it.copy(setupCardDismissed = true) } },
        onMakeDefault = {
            // Some builds have no screen for the request; launching blindly would crash.
            if (role.canRequest()) {
                try {
                    roleLauncher.launch(role.requestIntent())
                } catch (e: ActivityNotFoundException) {
                    Log.w("Settings", "No screen for the default SMS request", e)
                    Toast.makeText(context, cantMakeDefault, Toast.LENGTH_LONG).show()
                }
            } else {
                Toast.makeText(context, cantMakeDefault, Toast.LENGTH_LONG).show()
            }
        },
        canLock = canLock,
        language = language.takeIf { AppLanguage.supported },
        onLanguageChange = { choice ->
            language = choice
            AppLanguage.apply(context, choice)
        },
        onAppLockChange = { on ->
            // Proves the lock works (and that it's the owner) before turning it on or off.
            app.lock.authenticate(context, if (on) lockOnTitle else lockOffTitle) { ok ->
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

/** What the system reports about permissions, power, roles and SIMs; the defaults hide every warning. */
private data class SystemState(
    val canOverlay: Boolean = true,
    val unrestricted: Boolean = true,
    val isDefault: Boolean = true,
    val sims: List<SimCard> = emptyList(),
)

/** Reads [SystemState]; binder calls, so call it off the main thread. */
private fun readSystem(context: Context, role: DefaultSmsRole, sims: SimCards) = SystemState(
    canOverlay = Settings.canDrawOverlays(context),
    unrestricted = batteryUnrestricted(context),
    isDefault = role.isDefault(),
    sims = sims.active(),
)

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
    /** Battery use is Unrestricted (or nothing restricts it); otherwise "Codes" asks for it. */
    batteryUnrestricted: Boolean = true,
    onAllowBattery: () -> Unit = {},
    /** Copies what happened to the last code popups, for a bug report. */
    onCopyPopupLog: () -> Unit = {},
    /** The phone has a screen lock, so app lock can be turned on. */
    canLock: Boolean = true,
    onAppLockChange: (Boolean) -> Unit = { on -> onUpdate { it.copy(appLock = on) } },
    /** Essage's own language; null hides the row (before Android 13). */
    language: AppLanguage? = null,
    onLanguageChange: (AppLanguage) -> Unit = {},
    /** Setup steps skipped and still undone; the card on top shows while there are any. */
    setupPending: List<SetupStep> = emptyList(),
    onOpenSetup: () -> Unit = {},
    onDismissSetup: () -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    var confirmOld by remember { mutableStateOf<OldMessagesAutoDelete?>(null) }
    confirmOld?.let { choice ->
        ConfirmDialog(
            title = stringResource(R.string.set_delete_old_title, oldMessagesLabel(choice).lowercase()),
            message = stringResource(R.string.set_delete_old_message),
            confirmLabel = stringResource(R.string.set_delete),
            onConfirm = {
                confirmOld = null
                onUpdate { it.copy(oldMessagesAutoDelete = choice) }
            },
            onDismiss = { confirmOld = null },
        )
    }
    LargeTitleScaffold(title = stringResource(R.string.set_title), onBack = onBack) { stagger ->
        if (setupPending.isNotEmpty()) {
            item(key = "setup") {
                Box(Modifier.padding(bottom = spacing.sectionGap).animateItem()) {
                    SetupCard(pending = setupPending, onContinue = onOpenSetup, onDismiss = onDismissSetup)
                }
            }
        }
        item(key = "appearance") {
            Section(stringResource(R.string.set_section_appearance), stagger, 1) {
                GroupCard {
                    CardRow(
                        title = stringResource(R.string.set_theme),
                        subtitle = stringResource(R.string.set_theme_detail),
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
                        title = stringResource(R.string.set_text_size),
                        subtitle = stringResource(R.string.set_text_size_detail),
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
                            title = stringResource(R.string.set_language),
                            detail = stringResource(R.string.set_language_detail),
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
            Section(stringResource(R.string.set_section_codes), stagger, 2) {
                if (settings.otpOverlay && !canOverlay) {
                    NoticeCard(
                        text = stringResource(R.string.set_overlay_notice),
                        glyph = GlyphType.Sparkle,
                        modifier = Modifier.padding(bottom = spacing.m),
                    ) {
                        EssageButton(
                            text = stringResource(R.string.set_allow_popup),
                            style = EssageButtonStyle.Accent,
                            onClick = onAllowOverlay,
                        )
                    }
                } else if (settings.otpOverlay && !batteryUnrestricted) {
                    NoticeCard(
                        text = stringResource(R.string.set_battery_notice),
                        glyph = GlyphType.Clock,
                        modifier = Modifier.padding(bottom = spacing.m),
                    ) {
                        EssageButton(
                            text = stringResource(R.string.set_allow_battery),
                            style = EssageButtonStyle.Accent,
                            onClick = onAllowBattery,
                        )
                    }
                }
                GroupCard {
                    SwitchCardRow(
                        title = stringResource(R.string.set_code_popup),
                        detail = stringResource(R.string.set_code_popup_detail),
                        glyph = GlyphType.Sparkle,
                        hue = 0.3f,
                        checked = settings.otpOverlay,
                        onCheckedChange = { on -> onUpdate { it.copy(otpOverlay = on) } },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.set_auto_copy),
                        detail = stringResource(R.string.set_auto_copy_detail),
                        glyph = GlyphType.Copy,
                        hue = 0.4f,
                        checked = settings.otpAutoCopy,
                        onCheckedChange = { on -> onUpdate { it.copy(otpAutoCopy = on) } },
                        divider = true,
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.set_hide_codes_lock),
                        detail = stringResource(R.string.set_hide_codes_lock_detail),
                        glyph = GlyphType.Mute,
                        hue = 0.5f,
                        checked = settings.otpHideOnLockScreen,
                        onCheckedChange = { on -> onUpdate { it.copy(otpHideOnLockScreen = on) } },
                        divider = true,
                    )
                    ChoiceCardRow(
                        title = stringResource(R.string.set_clear_clipboard),
                        detail = stringResource(R.string.set_clear_clipboard_detail),
                        glyph = GlyphType.Clock,
                        hue = 0.55f,
                        options = ClipboardClear.entries.map { it to clipboardClearLabel(it) },
                        selected = settings.otpClearClipboard,
                        onSelect = { choice -> onUpdate { it.copy(otpClearClipboard = choice) } },
                        divider = true,
                    )
                    ChoiceCardRow(
                        title = stringResource(R.string.set_delete_old_codes),
                        detail = stringResource(R.string.set_delete_old_codes_detail),
                        glyph = GlyphType.Trash,
                        hue = 0.65f,
                        options = CodeAutoDelete.entries.map { it to codeAutoDeleteLabel(it) },
                        selected = settings.otpAutoDelete,
                        onSelect = { choice -> onUpdate { it.copy(otpAutoDelete = choice) } },
                        divider = true,
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.set_codes_out_of_inbox),
                        detail = stringResource(R.string.set_codes_out_of_inbox_detail),
                        glyph = GlyphType.Archive,
                        hue = 0.7f,
                        checked = settings.otpHideFromInbox,
                        onCheckedChange = { on -> onUpdate { it.copy(otpHideFromInbox = on) } },
                        divider = true,
                    )
                    if (canOverlay) {
                        CardRow(
                            title = stringResource(R.string.set_test_popup),
                            subtitle = stringResource(R.string.set_test_popup_detail),
                            leading = { IconTile(GlyphType.Check, hue = 0.6f) },
                            trailing = { Chevron() },
                            onClick = onTestPopup,
                            divider = true,
                        )
                    }
                    CardRow(
                        title = stringResource(R.string.set_popup_log),
                        subtitle = stringResource(R.string.set_popup_log_detail),
                        leading = { IconTile(GlyphType.Copy, hue = 0.75f) },
                        onClick = onCopyPopupLog,
                        divider = true,
                    )
                }
            }
        }
        item(key = "messages") {
            Section(stringResource(R.string.set_section_messages), stagger, 3) {
                GroupCard {
                    SwitchCardRow(
                        title = stringResource(R.string.set_delivery_reports),
                        detail = stringResource(R.string.set_delivery_reports_detail),
                        glyph = GlyphType.Read,
                        hue = 0.1f,
                        checked = settings.deliveryReports,
                        onCheckedChange = { on -> onUpdate { it.copy(deliveryReports = on) } },
                    )
                    SwitchCardRow(
                        title = stringResource(R.string.set_auto_download_mms),
                        detail = stringResource(R.string.set_auto_download_mms_detail),
                        glyph = GlyphType.Image,
                        hue = 0.25f,
                        checked = settings.autoDownloadMms,
                        onCheckedChange = { on -> onUpdate { it.copy(autoDownloadMms = on) } },
                        divider = true,
                    )
                    ChoiceCardRow(
                        title = stringResource(R.string.set_link_previews),
                        detail = stringResource(R.string.set_link_previews_detail),
                        glyph = GlyphType.Image,
                        hue = 0.28f,
                        options = LinkPreviews.entries.map { it to linkPreviewsLabel(it) },
                        selected = settings.linkPreviews,
                        onSelect = { choice -> onUpdate { it.copy(linkPreviews = choice) } },
                        divider = true,
                    )
                    if (onOpenStarred != null) {
                        CardRow(
                            title = stringResource(R.string.set_starred),
                            subtitle = stringResource(R.string.set_starred_detail),
                            leading = { IconTile(GlyphType.Sparkle, hue = 0.3f) },
                            trailing = { Chevron() },
                            onClick = onOpenStarred,
                            divider = true,
                        )
                    }
                    if (sims.size > 1) {
                        CardRow(
                            title = stringResource(R.string.set_default_sim),
                            subtitle = stringResource(R.string.set_default_sim_detail),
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
                                text = stringResource(R.string.set_option_system),
                                selected = preferred == -1,
                                onClick = { onUpdate { it.copy(preferredSubscriptionId = -1) } },
                            )
                            val simSlot = stringResource(R.string.conv_sim_slot)
                            sims.forEach { sim ->
                                Tag(
                                    text = "${SimChoice.slotLabel(sim) { slot -> simSlot.format(slot) }} · ${sim.label}",
                                    selected = preferred == sim.subscriptionId,
                                    onClick = { onUpdate { it.copy(preferredSubscriptionId = sim.subscriptionId) } },
                                )
                            }
                        }
                    }
                }
            }
        }
        item(key = "security") {
            Section(stringResource(R.string.set_section_lock), stagger, 4) {
                GroupCard {
                    CardRow(
                        title = stringResource(R.string.set_app_lock),
                        subtitle = if (canLock || settings.appLock) {
                            stringResource(R.string.set_app_lock_detail)
                        } else {
                            stringResource(R.string.set_app_lock_needs_screen_lock)
                        },
                        leading = { IconTile(hue = 0.15f) { size, tint -> MessageGlyphIcon(MessageGlyph.Lock, size = size, color = tint) } },
                        trailing = {
                            EssageSwitch(
                                checked = settings.appLock,
                                onCheckedChange = onAppLockChange,
                                enabled = canLock || settings.appLock,
                            )
                        },
                        checked = settings.appLock,
                        onCheckedChange = onAppLockChange,
                        enabled = canLock || settings.appLock,
                    )
                    if (settings.appLock) {
                        ChoiceCardRow(
                            title = stringResource(R.string.set_lock_again),
                            detail = stringResource(R.string.set_lock_again_detail),
                            glyph = GlyphType.Clock,
                            hue = 0.2f,
                            options = LockAfter.entries.map { it to lockAfterLabel(it) },
                            selected = settings.lockAfter,
                            onSelect = { choice -> onUpdate { it.copy(lockAfter = choice) } },
                            divider = true,
                        )
                    }
                    ChoiceCardRow(
                        title = stringResource(R.string.set_notification_text),
                        detail = stringResource(R.string.set_notification_text_detail),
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
            Section(stringResource(R.string.set_section_cleanup), stagger, 4) {
                GroupCard {
                    ChoiceCardRow(
                        title = stringResource(R.string.set_delete_spam),
                        detail = stringResource(R.string.set_delete_spam_detail),
                        glyph = GlyphType.Block,
                        hue = 0.35f,
                        options = SpamAutoDelete.entries.map { it to spamAutoDeleteLabel(it) },
                        selected = settings.spamAutoDelete,
                        onSelect = { choice -> onUpdate { it.copy(spamAutoDelete = choice) } },
                    )
                    ChoiceCardRow(
                        title = stringResource(R.string.set_delete_old_messages),
                        detail = stringResource(R.string.set_delete_old_messages_detail),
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
            Section(stringResource(R.string.set_section_privacy), stagger, 4) {
                GroupCard {
                    CardRow(
                        title = stringResource(R.string.set_blocked_numbers),
                        subtitle = stringResource(R.string.set_blocked_numbers_detail),
                        leading = { IconTile(GlyphType.Block) },
                        trailing = { Chevron() },
                        onClick = onOpenBlocked,
                    )
                    if (onOpenSpamFilters != null) {
                        CardRow(
                            title = stringResource(R.string.set_spam_filters),
                            subtitle = stringResource(R.string.set_spam_filters_detail),
                            leading = { IconTile(GlyphType.Block, hue = 0.3f) },
                            trailing = { Chevron() },
                            onClick = onOpenSpamFilters,
                            divider = true,
                        )
                    }
                    CardRow(
                        title = stringResource(R.string.set_scheduled_messages),
                        subtitle = stringResource(R.string.set_scheduled_messages_detail),
                        leading = { IconTile(GlyphType.Clock, hue = 0.55f) },
                        trailing = { Chevron() },
                        onClick = onOpenScheduled,
                        divider = true,
                    )
                }
            }
        }
        item(key = "backup") {
            Section(stringResource(R.string.set_section_backup), stagger, 5) {
                GroupCard { Box(Modifier.padding(spacing.cardPadding)) { backupSection() } }
            }
        }
        item(key = "default") {
            Section(stringResource(R.string.set_section_default), stagger, 6) {
                GroupCard {
                    CardRow(
                        title = stringResource(if (isDefault) R.string.set_is_default else R.string.set_not_default),
                        subtitle = stringResource(if (isDefault) R.string.set_is_default_detail else R.string.set_not_default_detail),
                        leading = { IconTile(if (isDefault) GlyphType.Check else GlyphType.Compose, hue = 0.7f) },
                        trailing = { Tag(text = stringResource(if (isDefault) R.string.set_tag_default else R.string.set_tag_not_default), accent = isDefault) },
                    )
                    if (!isDefault) {
                        EssageButton(
                            text = stringResource(R.string.set_make_default),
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
                text = stringResource(R.string.set_version, version),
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

/** A card row with a switch at its end; the whole row toggles it, and a screen reader sees one switch. */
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
        checked = checked,
        onCheckedChange = onCheckedChange,
        divider = divider,
    )
}

/** A card row whose choices sit under it as pills, like the theme picker. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceCardRow(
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

@Composable
internal fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.System -> stringResource(R.string.set_option_system)
    ThemeMode.Light -> stringResource(R.string.set_theme_light)
    ThemeMode.Dark -> stringResource(R.string.set_theme_dark)
}

@Composable
internal fun textSizeLabel(step: TextSize): String = when (step) {
    TextSize.Small -> stringResource(R.string.set_size_small)
    TextSize.Default -> stringResource(R.string.set_size_default)
    TextSize.Large -> stringResource(R.string.set_size_large)
}

@Composable
internal fun clipboardClearLabel(value: ClipboardClear): String = when (value) {
    ClipboardClear.Off -> stringResource(R.string.set_option_off)
    ClipboardClear.OneMinute -> pluralStringResource(R.plurals.set_minutes, 1, 1)
    ClipboardClear.FiveMinutes -> pluralStringResource(R.plurals.set_minutes, 5, 5)
}

@Composable
internal fun codeAutoDeleteLabel(value: CodeAutoDelete): String = when (value) {
    CodeAutoDelete.Off -> stringResource(R.string.set_option_off)
    CodeAutoDelete.FifteenMinutes -> pluralStringResource(R.plurals.set_minutes, 15, 15)
    CodeAutoDelete.OneHour -> pluralStringResource(R.plurals.set_hours, 1, 1)
    CodeAutoDelete.TwentyFourHours -> pluralStringResource(R.plurals.set_hours, 24, 24)
    CodeAutoDelete.SevenDays -> pluralStringResource(R.plurals.set_days, 7, 7)
    CodeAutoDelete.ThirtyDays -> pluralStringResource(R.plurals.set_days, 30, 30)
}

/** Each language by its own name, so it can be found whatever the current one is. */
@Composable
internal fun languageLabel(value: AppLanguage): String = when (value) {
    AppLanguage.System -> stringResource(R.string.set_option_system)
    AppLanguage.English -> "English"
    AppLanguage.Persian -> "فارسی"
}

@Composable
internal fun spamAutoDeleteLabel(value: SpamAutoDelete): String = when (value) {
    SpamAutoDelete.Off -> stringResource(R.string.set_option_off)
    SpamAutoDelete.SevenDays -> pluralStringResource(R.plurals.set_days, 7, 7)
    SpamAutoDelete.ThirtyDays -> pluralStringResource(R.plurals.set_days, 30, 30)
}

@Composable
internal fun oldMessagesLabel(value: OldMessagesAutoDelete): String = when (value) {
    OldMessagesAutoDelete.Off -> stringResource(R.string.set_option_off)
    OldMessagesAutoDelete.SixMonths -> pluralStringResource(R.plurals.set_months, 6, 6)
    OldMessagesAutoDelete.OneYear -> pluralStringResource(R.plurals.set_years, 1, 1)
    OldMessagesAutoDelete.TwoYears -> pluralStringResource(R.plurals.set_years, 2, 2)
}

@Composable
internal fun lockAfterLabel(value: LockAfter): String = when (value) {
    LockAfter.Immediately -> stringResource(R.string.set_lock_right_away)
    LockAfter.OneMinute -> pluralStringResource(R.plurals.set_minutes, 1, 1)
    LockAfter.FiveMinutes -> pluralStringResource(R.plurals.set_minutes, 5, 5)
    LockAfter.FifteenMinutes -> pluralStringResource(R.plurals.set_minutes, 15, 15)
}

@Composable
internal fun notificationPreviewLabel(value: NotificationPreview): String = when (value) {
    NotificationPreview.Show -> stringResource(R.string.set_preview_show)
    NotificationPreview.HideOnLockScreen -> stringResource(R.string.set_preview_hide_lock)
    NotificationPreview.Hide -> stringResource(R.string.set_preview_always_hide)
}

@Composable
internal fun linkPreviewsLabel(value: LinkPreviews): String = when (value) {
    LinkPreviews.On -> stringResource(R.string.set_option_on)
    LinkPreviews.WifiOnly -> stringResource(R.string.set_wifi_only)
    LinkPreviews.Off -> stringResource(R.string.set_option_off)
}

/** Exempt from battery optimization: Android's "Unrestricted", which Samsung's app sleeping honors. */
private fun batteryUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) != false

// BuildConfig is off by default in AGP 9, so ask the package manager.
private fun versionName(context: Context): String = try {
    val pm = context.packageManager
    val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
    } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(context.packageName, 0)
    }
    "${info.versionName ?: "?"} (${PackageInfoCompat.getLongVersionCode(info)})"
} catch (e: PackageManager.NameNotFoundException) {
    "?"
}
