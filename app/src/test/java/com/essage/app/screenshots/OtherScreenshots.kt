package com.essage.app.screenshots

import androidx.compose.runtime.remember
import com.essage.app.catalog.CatalogScreen
import com.essage.app.compose.ContactNumber
import com.essage.app.compose.NewMessageContent
import com.essage.app.compose.NewMessageState
import com.essage.app.compose.PickedRecipient
import com.essage.app.onboarding.OnboardingScreen
import com.essage.app.search.SearchContent
import com.essage.app.search.SearchGroup
import com.essage.app.search.SearchUiState
import com.essage.app.settings.AppSettings
import com.essage.app.settings.TextSize
import com.essage.app.settings.BackupKind
import com.essage.app.settings.BackupSectionContent
import com.essage.app.settings.BackupState
import com.essage.app.settings.BlockedContent
import com.essage.app.settings.ScheduledContent
import com.essage.app.settings.SettingsContent
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.SearchHit
import org.junit.Test
import org.robolectric.annotation.Config

class OtherScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    @Test
    fun onboarding() = snap("onboarding") {
        OnboardingScreen(askedBefore = true, onMakeDefault = {})
    }

    @Test
    fun newMessage() = snap("new-message") {
        NewMessageContent(
            state = NewMessageState(
                query = "",
                recents = listOf(
                    Fakes.person("Mara Okafor", "+15551230001"),
                    Fakes.person("Dad", "+15551230002"),
                    Fakes.person(null, "+15559876543"),
                ),
                contacts = listOf(
                    ContactNumber("Ada Lovelace", "+15551110001", "Mobile"),
                    ContactNumber("Grace Hopper", "+15551110002", "Work"),
                    ContactNumber("Katherine Johnson", "+15551110003", null),
                ),
                picked = listOf(
                    PickedRecipient("+15551230004", "Jonas"),
                    PickedRecipient("+15551230005", "Ines"),
                    PickedRecipient("+15551230006", "Theo Vandenberghe-Alvarez"),
                ),
            ),
            onBack = {},
            onQueryChange = {},
            onChoose = { _, _ -> },
            onAdd = { _, _ -> },
            onRemove = {},
            onOpenPicked = {},
        )
    }

    @Test
    fun newMessageNumber() = snap("new-message-number") {
        NewMessageContent(
            state = NewMessageState(query = "+1 555 0100", direct = "+15550100"),
            onBack = {},
            onQueryChange = {},
            onChoose = { _, _ -> },
            onAdd = { _, _ -> },
            onRemove = {},
            onOpenPicked = {},
        )
    }

    @Test
    fun search() = snap("search-results") {
        val messages = Fakes.oneToOneMessages
        val hits = messages.filter { it.body.contains("mar", ignoreCase = true) }.map { SearchHit(1, it, "Mara Okafor") }
        val market = Fakes.message("Meet at the market entrance, by the flower stall", 3 * Fakes.DAY, Direction.Outgoing)
        SearchContent(
            state = SearchUiState(
                query = "mar",
                people = listOf(
                    Conversation(1, listOf(Fakes.person("Mara Okafor", "+15551230001")), "", Fakes.now, 0),
                    Conversation(
                        40,
                        listOf(Fakes.person("Marco", "+15551230040"), Fakes.person("Ines", "+15551230005")),
                        "",
                        Fakes.now,
                        0,
                    ),
                ),
                groups = listOf(
                    SearchGroup(1, "Mara Okafor", hits.asReversed()),
                    SearchGroup(4, "Jonas, Ines, Theo", listOf(SearchHit(4, market, "Jonas, Ines, Theo"))),
                ),
                resultsFor = "mar",
            ),
            onBack = {},
            onQueryChange = {},
            onOpenConversation = { _, _, _, _ -> },
        )
    }

    @Test
    fun searchEmpty() = snap("search-empty") {
        SearchContent(state = SearchUiState(), onBack = {}, onQueryChange = {}, onOpenConversation = { _, _, _, _ -> })
    }

    @Test
    fun searchNoMatches() = snap("search-no-matches") {
        SearchContent(
            state = SearchUiState(query = "zebra", resultsFor = "zebra"),
            onBack = {},
            onQueryChange = {},
            onOpenConversation = { _, _, _, _ -> },
        )
    }

    private fun settings(
        name: String,
        backup: BackupState,
        fontScale: Float = 1f,
        spamFilters: Boolean = false,
        textSize: TextSize = TextSize.Default,
    ) = snap(name, fontScale = fontScale, textScale = textSize.scale) {
        SettingsContent(
            settings = AppSettings(themeMode = ThemeMode.Dark, textSize = textSize, otpOverlay = true, deliveryReports = true, preferredSubscriptionId = 2),
            canOverlay = false,
            isDefault = true,
            sims = Fakes.twoSims,
            version = "0.0.1-dev",
            onUpdate = {},
            onBack = {},
            onOpenCatalog = {},
            onOpenBlocked = {},
            onOpenScheduled = {},
            onAllowOverlay = {},
            onTestPopup = {},
            onMakeDefault = {},
            backupSection = {
                BackupSectionContent(
                    state = backup,
                    includeMedia = false,
                    onIncludeMediaChange = {},
                    onExport = {},
                    onImport = {},
                    onCancel = {},
                    onDismiss = {},
                )
            },
            onOpenSpamFilters = if (spamFilters) ({}) else null,
        )
    }

    /** The Appearance section (theme and text size, with the live preview) at the largest text size. */
    @Test
    fun settingsAppearanceLargest() = settings("settings-appearance-largest", BackupState.Idle, textSize = TextSize.Largest)

    /** The same, on a phone whose own font size is already large. */
    @Test
    fun settingsAppearanceLargestBigSystem() =
        settings("settings-appearance-largest-system130", BackupState.Idle, fontScale = 1.3f, textSize = TextSize.Largest)

    @Test
    fun settingsTop() = settings("settings", BackupState.Idle)

    /** Every section in one tall picture, with an export running. */
    @Test
    @Config(qualifiers = TALL)
    fun settingsAll() = settings("settings-all", BackupState.Running(BackupKind.Export, 1_240, 5_812), spamFilters = true)

    @Test
    @Config(qualifiers = TALL)
    fun settingsAllFontScale() = settings("settings-all-fontscale-150", BackupState.Failed(BackupKind.Import, "Not an Essage backup file"), 1.5f)

    @Test
    fun blocked() = snap("blocked") {
        BlockedContent(
            blocked = listOf("+15559876543", "+447700900123", "WIN-BIG", "+33 6 12 34 56 78"),
            systemList = false,
            input = "",
            onInputChange = {},
            onBlock = {},
            onUnblock = {},
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
        )
    }

    @Test
    fun blockedEmpty() = snap("blocked-empty") {
        BlockedContent(
            blocked = emptyList(),
            systemList = true,
            input = "+1555",
            onInputChange = {},
            onBlock = {},
            onUnblock = {},
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
        )
    }

    @Test
    fun scheduled() = snap("scheduled") {
        ScheduledContent(
            messages = Fakes.scheduledList,
            labels = Fakes.scheduledLabels,
            canExact = false,
            now = Fakes.now,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            onAllowExact = {},
            onSelect = {},
        )
    }

    @Test
    fun scheduledEmpty() = snap("scheduled-empty") {
        ScheduledContent(
            messages = emptyList(),
            labels = emptyMap(),
            canExact = true,
            now = Fakes.now,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            onAllowExact = {},
            onSelect = {},
        )
    }

    @Test
    fun catalog() = snap("catalog") {
        CatalogScreen(themeMode = ThemeMode.System, onThemeModeChange = {})
    }

    @Test
    @Config(qualifiers = "w412dp-h3200dp-xxhdpi")
    fun catalogAll() = snap("catalog-all") {
        CatalogScreen(themeMode = ThemeMode.System, onThemeModeChange = {})
    }
}
