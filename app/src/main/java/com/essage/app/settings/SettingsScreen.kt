package com.essage.app.settings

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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.essageApp
import com.essage.app.lock.AppLock
import com.essage.app.money.MoneyExport
import com.essage.app.money.rememberMoneyState
import com.essage.app.onboarding.openBatterySettings
import com.essage.app.onboarding.openOverlaySettings
import com.essage.app.onboarding.pendingSetupSteps
import com.essage.app.bank.BankCards
import com.essage.app.bank.MoneyText
import com.essage.app.otp.OtpOverlay
import com.essage.core.intelligence.ShortMoney
import com.essage.app.otp.PopupLog
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.CardRowTextStart
import com.essage.app.ui.IconTile
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphIcon
import com.essage.app.util.SharedFiles
import com.essage.app.util.copyPlain
import com.essage.core.data.MoneyStore
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.telephony.DefaultSmsRole
import com.essage.core.telephony.SimCards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings: its first screen when [page] is null (the categories, search and the setup card),
 * otherwise that one category. [focusRow] is a row of [page] that search led to: the page
 * scrolls to it and flashes it.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenScheduled: () -> Unit,
    page: SettingsPage? = null,
    focusRow: String? = null,
    onOpenPage: (SettingsPage, String?) -> Unit = { _, _ -> },
    /** Opens the spam filter lists; the row stays hidden until this is wired up. */
    onOpenSpamFilters: (() -> Unit)? = null,
    /** Opens the starred messages; the row stays hidden until this is wired up. */
    onOpenStarred: (() -> Unit)? = null,
    /** Opens the setup tour at the first step left; the card stays hidden until this is wired up. */
    onOpenSetup: (() -> Unit)? = null,
    onOpenMoneyPage: (MoneyPage) -> Unit = {},
) {
    val context = LocalContext.current
    val app = context.essageApp
    val store = app.settings
    val settings by store.settings.collectAsStateWithLifecycle()

    // All of this can change behind our back in system settings, so it is re-read on every resume.
    // The reads are binder calls (app ops, power, roles, subscriptions), so they run off the main
    // thread; until the first one lands the optimistic values keep the warnings hidden.
    var system by remember { mutableStateOf(SettingsSystem()) }
    val scope = rememberCoroutineScope()
    val role = app.telephony.role
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            val read = withContext(Dispatchers.IO) { readSystem(context, role, app.telephony.sims) }
            system = read.copy(version = system.version, canLock = system.canLock, language = system.language)
        }
        onPauseOrDispose { job.cancel() }
    }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        scope.launch { system = system.copy(isDefault = withContext(Dispatchers.IO) { role.isDefault() }) }
    }
    LaunchedEffect(Unit) {
        val (version, canLock, language) = withContext(Dispatchers.IO) {
            Triple(versionName(context), AppLock.canLock(context), AppLanguage.current(context).takeIf { AppLanguage.supported })
        }
        system = system.copy(version = version, canLock = canLock, language = language)
    }
    val popupLogCopied = stringResource(R.string.set_popup_log_copied)
    val cantMakeDefault = stringResource(R.string.set_cant_make_default)
    val cantExport = stringResource(R.string.set_money_export_failed)
    val lockOnTitle = stringResource(R.string.set_lock_turn_on)
    val lockOffTitle = stringResource(R.string.set_lock_turn_off)

    val actions = SettingsActions(
        onUpdate = store::update,
        onOpenPage = onOpenPage,
        onOpenBlocked = onOpenBlocked,
        onOpenScheduled = onOpenScheduled,
        onOpenSpamFilters = onOpenSpamFilters,
        onOpenStarred = onOpenStarred,
        onOpenSetup = onOpenSetup ?: {},
        onDismissSetup = { store.update { it.copy(setupCardDismissed = true) } },
        onAllowOverlay = { openOverlaySettings(context) },
        onAllowBattery = { openBatterySettings(context) },
        onCopyPopupLog = {
            copyPlain(context, PopupLog.text(context), "popup log")
            Toast.makeText(context, popupLogCopied, Toast.LENGTH_SHORT).show()
        },
        onTestPopup = { OtpOverlay.show(context, "Essage", "482913") },
        onTestBankCard = {
            // Tapped again: a fresh one, not a queue of them.
            OtpOverlay.dismiss()
            OtpOverlay.showMoney(context, BankCards.sample(context, asks = settings.money))
        },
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
        onLanguageChange = { choice ->
            system = system.copy(language = choice)
            AppLanguage.apply(context, choice)
        },
        onAppLockChange = { on ->
            // Proves the lock works (and that it's the owner) before turning it on or off.
            app.lock.authenticate(context, if (on) lockOnTitle else lockOffTitle) { ok ->
                if (ok) store.update { it.copy(appLock = on) }
            }
        },
        onRetryBrands = { app.brands.retry() },
        onOpenMoneyPage = onOpenMoneyPage,
        onMoneyStore = { work -> app.appScope.launch { work(app.money.store) } },
        onExportMoney = {
            scope.launch {
                try {
                    val state = withContext(Dispatchers.IO) { app.money.state.first() }
                    val uri = SharedFiles.write(context, MoneyExport.csv(context, state), MoneyExport.TYPE, "essage-financials.csv")
                    context.startActivity(SharedFiles.shareIntent(uri, MoneyExport.TYPE))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Settings", "Could not export the financials", e)
                    Toast.makeText(context, cantExport, Toast.LENGTH_LONG).show()
                }
            }
        },
        onOpenLink = { url -> openLink(context, url) },
    )

    val updates = app.updates
    val updateUi by updates.ui.collectAsStateWithLifecycle()
    val brandsUi by app.brands.ui.collectAsStateWithLifecycle()
    // Back from Android's "Install unknown apps" screen: an install waiting for it carries on.
    LifecycleResumeEffect(updates) {
        updates.onResume()
        onPauseOrDispose {}
    }

    if (page == null) {
        SettingsRootContent(
            settings = settings,
            system = system,
            actions = actions,
            onBack = onBack,
            updateAvailable = updateUi.updateAvailable,
            setupPending = if (onOpenSetup != null && settings.setupSeen && !settings.setupCardDismissed) {
                pendingSetupSteps(settings.otpOverlay, system.canOverlay, settings.setupSpamChosen)
            } else {
                emptyList()
            },
        )
    } else {
        SettingsPageContent(
            page = page,
            settings = settings,
            system = system,
            actions = actions,
            onBack = onBack,
            focusRow = focusRow,
            backupSection = {
                BackupSection(
                    controller = app.backup,
                    includeMedia = settings.backupIncludeMedia,
                    onIncludeMediaChange = { on -> store.update { it.copy(backupIncludeMedia = on) } },
                )
            },
            brands = brandsUi,
            money = if (page == SettingsPage.Money) rememberMoneyState() else null,
            updates = updateUi,
            updateActions = UpdateActions(
                onCheck = updates::check,
                onDownload = { updates.download(install = true) },
                onCancel = updates::cancel,
                onInstall = updates::install,
                onAllowInstall = { updates.openInstallPermission(context) },
                onContinueInstall = { updates.continueInstall(context) },
                onAutoCheckChange = { on -> store.update { it.copy(autoUpdateCheck = on) } },
            ),
        )
    }
}

/** What the rows of Settings do; everything is a no-op unless given, so previews and tests set only what they need. */
class SettingsActions(
    val onUpdate: ((AppSettings) -> AppSettings) -> Unit = {},
    val onOpenPage: (SettingsPage, String?) -> Unit = { _, _ -> },
    val onOpenBlocked: () -> Unit = {},
    val onOpenScheduled: () -> Unit = {},
    /** Spam filter lists: a row on the spam page, shown once a screen is wired up. */
    val onOpenSpamFilters: (() -> Unit)? = null,
    /** Starred messages: a row on the first screen, shown once a screen is wired up. */
    val onOpenStarred: (() -> Unit)? = null,
    val onOpenSetup: () -> Unit = {},
    val onDismissSetup: () -> Unit = {},
    val onAllowOverlay: () -> Unit = {},
    val onAllowBattery: () -> Unit = {},
    /** Copies what happened to the last code popups, for a bug report. */
    val onCopyPopupLog: () -> Unit = {},
    val onTestPopup: () -> Unit = {},
    val onTestBankCard: () -> Unit = {},
    val onMakeDefault: () -> Unit = {},
    val onLanguageChange: (AppLanguage) -> Unit = {},
    /** Null: the switch just stores the choice. */
    val onAppLockChange: ((Boolean) -> Unit)? = null,
    /** Fetches the business list again after it failed. */
    val onRetryBrands: () -> Unit = {},
    /** The longer lists behind the Financials page. */
    val onOpenMoneyPage: (MoneyPage) -> Unit = {},
    /** Changes what is kept about the user's money. */
    val onMoneyStore: (suspend (MoneyStore) -> Unit) -> Unit = {},
    /** Hands the payments over as a table. */
    val onExportMoney: () -> Unit = {},
    /** Opens a web page in the browser. */
    val onOpenLink: (String) -> Unit = {},
)

/** Reads [SettingsSystem]'s permissions, power, role and SIMs; binder calls, so call it off the main thread. */
private fun readSystem(context: Context, role: DefaultSmsRole, sims: SimCards) = SettingsSystem(
    canOverlay = Settings.canDrawOverlays(context),
    batteryUnrestricted = batteryUnrestricted(context),
    isDefault = role.isDefault(),
    sims = sims.active(),
)

private fun openLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("Settings", "No browser for a link", e)
    }
}

/** A titled card group on a settings page; the label is left out when [title] is null. */
@Composable
internal fun SettingsGroup(title: String?, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = EssageTheme.spacing.gutter)) {
        if (title != null) CardLabel(title) else Spacer(Modifier.height(EssageTheme.spacing.l))
        content()
    }
}

/** The row search led to and how strongly it still glows (1 on arrival, fading to 0). */
internal class RowFlash(val key: String, val strength: State<Float>)

internal val LocalRowFlash = staticCompositionLocalOf<RowFlash?> { null }

/** Remembers a flash for [key] that fades out once, a moment after the page opens. */
@Composable
internal fun rememberRowFlash(key: String?): RowFlash? {
    if (key == null) return null
    // Saved, so coming back to the page (from Blocked numbers, say) doesn't flash it again.
    var shown by rememberSaveable(key) { mutableStateOf(false) }
    val strength = remember(key) { Animatable(if (shown) 0f else 1f) }
    LaunchedEffect(key) {
        if (shown) return@LaunchedEffect
        delay(500)
        strength.animateTo(0f, tween(durationMillis = 1_400))
        shown = true
    }
    return remember(key) { RowFlash(key, strength.asState()) }
}

/** Tints this row while search's flash on [key] lasts. */
@Composable
internal fun Modifier.rowFlash(key: String): Modifier {
    val flash = LocalRowFlash.current ?: return this
    if (flash.key != key) return this
    val tint = EssageTheme.colors.accent
    return drawBehind { drawRect(tint.copy(alpha = 0.14f * flash.strength.value)) }
}

@Composable
internal fun ProvideRowFlash(flash: RowFlash?, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalRowFlash provides flash, content = content)

/** A card row with a switch at its end; the whole row toggles it, and a screen reader sees one switch. */
@Composable
internal fun SwitchCardRow(
    key: String,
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
        modifier = Modifier.rowFlash(key),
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
    key: String = title,
) {
    val spacing = EssageTheme.spacing
    Column(Modifier.rowFlash(key)) {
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
}

/** An icon tile drawn with one of the message glyphs (lock, star, info, link, person). */
@Composable
internal fun MessageIconTile(glyph: MessageGlyph, hue: Float) =
    IconTile(hue = hue) { size, tint -> MessageGlyphIcon(glyph, size = size, color = tint) }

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
internal fun bankMinimumLabel(value: BankMinimum): String = when (value) {
    BankMinimum.Every -> stringResource(R.string.set_bank_minimum_every)
    else -> stringResource(R.string.set_bank_minimum_from, MoneyText.short(LocalContext.current, ShortMoney.amount(value.rials)))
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
