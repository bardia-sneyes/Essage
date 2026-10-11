package com.essage.app.screenshots

import androidx.compose.runtime.remember
import com.essage.app.settings.SpamFilterActions
import com.essage.app.settings.SpamFiltersContent
import com.essage.core.data.SpamListsState
import com.essage.core.data.SpamWord
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamDefaults
import org.junit.Test
import org.robolectric.annotation.Config

class SpamFiltersScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private val state = SpamListsState(
        words = listOf(SpamWord("crypto doubler", isDefault = false), SpamWord("سود روزانه تضمینی", isDefault = false)) +
            SpamDefaults.WORDS.filter { it != "tax refund" }.take(18).map { SpamWord(it, isDefault = true) },
        senders = listOf(
            SenderPattern("+98990", isPrefix = true),
            SenderPattern("+15559876543"),
            SenderPattern("WIN-BIG"),
        ),
        allowed = listOf(SenderPattern("+15551230001"), SenderPattern("BANK", isPrefix = true)),
    )

    @Test
    fun spamFilters() = snap("spam-filters") {
        SpamFiltersContent(
            state = state,
            notifySpam = false,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            actions = SpamFilterActions(),
        )
    }

    /** The whole screen in one tall picture. */
    @Test
    @Config(qualifiers = TALL)
    fun spamFiltersAll() = snap("spam-filters-all") {
        SpamFiltersContent(
            state = state,
            notifySpam = true,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            actions = SpamFilterActions(),
        )
    }

    @Test
    fun spamFiltersEmpty() = snap("spam-filters-empty") {
        SpamFiltersContent(
            state = SpamListsState(),
            notifySpam = false,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            actions = SpamFilterActions(),
        )
    }

    @Test
    fun spamFiltersRtl() = snap("spam-filters-rtl", rtl = true) {
        SpamFiltersContent(
            state = state,
            notifySpam = false,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            actions = SpamFilterActions(),
        )
    }
}
