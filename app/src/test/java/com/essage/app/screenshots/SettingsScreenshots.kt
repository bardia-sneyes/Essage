package com.essage.app.screenshots

import com.essage.app.onboarding.SetupStep
import com.essage.app.settings.AppLanguage
import com.essage.app.settings.AppSettings
import com.essage.app.settings.BackupKind
import com.essage.app.settings.BackupSectionContent
import com.essage.app.settings.BackupState
import com.essage.app.settings.ClipboardClear
import com.essage.app.settings.CodeAutoDelete
import com.essage.app.settings.SettingsActions
import com.essage.app.settings.SettingsPage
import com.essage.app.settings.SettingsPageContent
import com.essage.app.settings.SettingsRootContent
import com.essage.app.settings.SettingsSystem
import com.essage.app.settings.TextSize
import com.essage.app.update.Release
import com.essage.app.update.ReleaseAsset
import com.essage.app.update.UpdateError
import com.essage.app.update.UpdateOffer
import com.essage.app.update.UpdatePhase
import com.essage.app.update.UpdateSupport
import com.essage.app.update.UpdateUi
import com.essage.core.designsystem.theme.ThemeMode
import org.junit.Test
import org.robolectric.annotation.Config

/** Settings' first screen, its search and every page, in English and Persian. */
class SettingsScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private val system = SettingsSystem(sims = Fakes.twoSims, language = AppLanguage.System, version = "0.0.3 (1013)")
    private val actions = SettingsActions(onOpenStarred = {}, onOpenSpamFilters = {})

    private fun root(
        name: String,
        rtl: Boolean = false,
        query: String = "",
        system: SettingsSystem = this.system,
        settings: AppSettings = AppSettings(),
        updateAvailable: Boolean = false,
    ) =
        snap(name, rtl = rtl) {
            SettingsRootContent(
                settings = settings,
                system = system,
                actions = actions,
                onBack = {},
                updateAvailable = updateAvailable,
                setupPending = if (query.isEmpty()) listOf(SetupStep.Popup, SetupStep.Spam) else emptyList(),
                initialQuery = query,
            )
        }

    private fun page(
        name: String,
        page: SettingsPage,
        rtl: Boolean = false,
        settings: AppSettings = AppSettings(),
        system: SettingsSystem = this.system,
        backup: BackupState = BackupState.Idle,
        fontScale: Float = 1f,
        focusRow: String? = null,
        advanceMillis: Long? = null,
        updates: UpdateUi? = null,
    ) = snap(name, rtl = rtl, fontScale = fontScale, textScale = settings.textSize.scale, advanceMillis = advanceMillis) {
        SettingsPageContent(
            page = page,
            settings = settings,
            system = system,
            actions = actions,
            onBack = {},
            focusRow = focusRow,
            backupSection = {
                BackupSectionContent(state = backup, includeMedia = false, onIncludeMediaChange = {}, onExport = {}, onImport = {}, onCancel = {}, onDismiss = {})
            },
            updates = updates,
        )
    }

    @Test
    @Config(qualifiers = "w412dp-h1400dp-xxhdpi")
    fun rootScreen() = root("settings-root")

    /** The popup lost its permission and Essage isn't the SMS app: both show on the first screen. */
    @Test
    @Config(qualifiers = "w412dp-h1400dp-xxhdpi")
    fun rootWarnings() = root("settings-root-warnings", system = system.copy(canOverlay = false, isDefault = false))

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h1400dp-xxhdpi")
    fun rootPersian() = root("settings-root-fa", rtl = true, system = system.copy(canOverlay = false))

    /** A newer Essage is out: the About row says so. */
    @Test
    @Config(qualifiers = "w412dp-h1400dp-xxhdpi")
    fun rootUpdate() = root("settings-root-update", updateAvailable = true)

    @Test
    fun searchEnglish() = root("settings-search", query = "clipboard")

    @Test
    fun searchLock() = root("settings-search-lock", query = "lock")

    /** Typed with Arabic ي and ك and no zero-width non-joiner: still finds یک‌بار and کد. */
    @Test
    @Config(qualifiers = "fa-ldrtl$PIXEL_SUFFIX")
    fun searchPersian() = root("settings-search-fa", rtl = true, query = "كد يكبار")

    @Test
    fun searchNothing() = root("settings-search-none", query = "zebra")

    @Test
    @Config(qualifiers = TALL)
    fun appearance() = page("settings-appearance", SettingsPage.Appearance, settings = AppSettings(themeMode = ThemeMode.Dark))

    /** The Appearance page at the largest text size, on a phone whose own font size is already large. */
    @Test
    @Config(qualifiers = TALL)
    fun appearanceLargest() =
        page("settings-appearance-largest-system130", SettingsPage.Appearance, settings = AppSettings(textSize = TextSize.Large), fontScale = 1.3f)

    @Test
    @Config(qualifiers = TALL)
    fun messages() = page("settings-messages", SettingsPage.Messages, settings = AppSettings(preferredSubscriptionId = 2))

    /** The one-time code options set away from their defaults, with the popup's permission missing. */
    @Test
    @Config(qualifiers = TALL)
    fun codes() = page(
        "settings-codes",
        SettingsPage.Codes,
        settings = AppSettings(
            otpAutoCopy = true,
            otpClearClipboard = ClipboardClear.FiveMinutes,
            otpAutoDelete = CodeAutoDelete.OneHour,
            otpHideFromInbox = true,
        ),
        system = system.copy(canOverlay = false),
    )

    @Test
    @Config(qualifiers = "fa-ldrtl$TALL_SUFFIX")
    fun codesPersian() = page("settings-codes-fa", SettingsPage.Codes, rtl = true)

    @Test
    @Config(qualifiers = TALL)
    fun codesFontScale() = page("settings-codes-fontscale-150", SettingsPage.Codes, fontScale = 1.5f)

    /** Search led here: the page opens scrolled to "Delete old codes", flashing it (the clock stops mid-flash). */
    @Test
    fun codesFocused() = page("settings-codes-focus", SettingsPage.Codes, focusRow = "delete_old_codes", advanceMillis = 1_000)

    @Test
    @Config(qualifiers = TALL)
    fun spam() = page("settings-spam", SettingsPage.Spam)

    @Test
    @Config(qualifiers = TALL)
    fun privacy() = page("settings-privacy", SettingsPage.Privacy, settings = AppSettings(appLock = true))

    @Test
    @Config(qualifiers = "fa-ldrtl$TALL_SUFFIX")
    fun privacyPersian() = page("settings-privacy-fa", SettingsPage.Privacy, rtl = true, settings = AppSettings(appLock = true))

    @Test
    @Config(qualifiers = TALL)
    fun storage() = page("settings-storage", SettingsPage.Storage, backup = BackupState.Running(BackupKind.Export, 1_240, 5_812))

    @Test
    @Config(qualifiers = "fa-ldrtl$TALL_SUFFIX")
    fun storagePersian() = page("settings-storage-fa", SettingsPage.Storage, rtl = true, backup = BackupState.Failed(BackupKind.Import, "Not an Essage backup file"))

    @Test
    @Config(qualifiers = TALL)
    fun about() = page("settings-about", SettingsPage.About, system = system.copy(isDefault = false))

    @Test
    @Config(qualifiers = "fa-ldrtl$TALL_SUFFIX")
    fun aboutPersian() = page("settings-about-fa", SettingsPage.About, rtl = true, updates = upToDate)

    private val offer = UpdateOffer(
        release = Release(
            tag = "v9.9.9",
            name = "Essage 9.9.9",
            notes = "**New**\n- A pocket calendar, made up for this picture.\n- Faster search.\n\n**Fixed**\n- Scrolling no longer jumps.\n\n**Verify the download**\n\n| | |\n",
            pageUrl = "https://example.com/release",
            draft = false,
            prerelease = false,
            assets = emptyList(),
        ),
        apk = ReleaseAsset("essage-9.9.9-9999.apk", 7_547_173, "https://example.com/a.apk"),
        checksums = ReleaseAsset("SHA256SUMS.txt", 88, "https://example.com/s.txt"),
        versionName = "9.9.9",
        versionCode = 9999,
    )
    private val available = UpdateUi(support = UpdateSupport.Supported, currentVersion = "0.0.3", offer = offer)
    private val upToDate = UpdateUi(support = UpdateSupport.Supported, currentVersion = "0.0.3", lastChecked = System.currentTimeMillis() - 2 * 60 * 60 * 1000)

    @Test
    @Config(qualifiers = TALL)
    fun updateAvailable() = page("settings-update-available", SettingsPage.About, updates = available)

    @Test
    @Config(qualifiers = "fa-ldrtl$TALL_SUFFIX")
    fun updateAvailablePersian() = page("settings-update-available-fa", SettingsPage.About, rtl = true, updates = available)

    @Test
    fun updateDownloading() = page("settings-update-downloading", SettingsPage.About, updates = available.copy(phase = UpdatePhase.Downloading(3_100_000, 7_547_173)))

    @Test
    fun updateNeedsPermission() = page("settings-update-permission", SettingsPage.About, updates = available.copy(phase = UpdatePhase.NeedsPermission))

    @Test
    fun updateInstalling() = page("settings-update-installing", SettingsPage.About, updates = available.copy(phase = UpdatePhase.Installing(confirming = true)))

    @Test
    fun updateCancelled() = page("settings-update-cancelled", SettingsPage.About, updates = available.copy(phase = UpdatePhase.Ready, error = UpdateError.InstallCancelled))

    @Test
    fun updateOffline() = page("settings-update-offline", SettingsPage.About, updates = upToDate.copy(error = UpdateError.Offline))

    @Test
    @Config(qualifiers = "fa-ldrtl$PIXEL_SUFFIX")
    fun updateCorruptPersian() = page("settings-update-corrupt-fa", SettingsPage.About, rtl = true, updates = available.copy(error = UpdateError.Corrupt))

    @Test
    fun updateUpToDate() = page("settings-update-up-to-date", SettingsPage.About, updates = upToDate)

    @Test
    fun updateTestBuild() = page("settings-update-test-build", SettingsPage.About, updates = UpdateUi(support = UpdateSupport.TestBuild))
}

private const val TALL_SUFFIX = "-w412dp-h2400dp-xxhdpi"
private const val PIXEL_SUFFIX = "-w412dp-h915dp-xxhdpi"
