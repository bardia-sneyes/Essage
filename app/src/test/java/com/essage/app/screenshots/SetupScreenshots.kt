package com.essage.app.screenshots

import com.essage.app.onboarding.SetupActions
import com.essage.app.onboarding.SetupCard
import com.essage.app.onboarding.SetupFlowContent
import com.essage.app.onboarding.SetupMode
import com.essage.app.onboarding.SetupStep
import com.essage.app.onboarding.SetupSystem
import com.essage.core.intelligence.AdsFilter
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.junit.Test
import org.robolectric.annotation.Config

class SetupScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private fun setup(
        name: String,
        step: SetupStep,
        system: SetupSystem = SetupSystem(),
        ads: AdsFilter = AdsFilter.Balanced,
        money: Boolean = true,
        mode: SetupMode = SetupMode.FirstRun,
        rtl: Boolean = false,
        // Past the entrances, into the guide's switch flip and with the demo popup down.
        millis: Long = 2_600,
    ) = snap(name, rtl = rtl, advanceMillis = millis) {
        SetupFlowContent(
            step = step,
            steps = SetupStep.entries,
            mode = mode,
            system = system,
            ads = ads,
            money = money,
            askedBefore = false,
            actions = SetupActions(),
        )
    }

    @Test
    fun popup() = setup("setup-popup", SetupStep.Popup)

    @Test
    fun popupAllowed() = setup("setup-popup-allowed", SetupStep.Popup, SetupSystem(canOverlay = true, batteryUnrestricted = true))

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h915dp-xxhdpi")
    fun popupPersian() = setup("setup-popup-fa", SetupStep.Popup, rtl = true)

    @Test
    fun spam() = setup("setup-spam", SetupStep.Spam)

    @Test
    fun spamStrict() = setup("setup-spam-strict", SetupStep.Spam, ads = AdsFilter.All)

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h915dp-xxhdpi")
    fun spamPersian() = setup("setup-spam-fa", SetupStep.Spam, rtl = true)

    @Test
    fun financials() = setup("setup-financials", SetupStep.Financials)

    /** The card has its label by now. */
    @Test
    fun financialsLabelled() = setup("setup-financials-labelled", SetupStep.Financials, millis = 4_600)

    @Test
    fun financialsOff() = setup("setup-financials-off", SetupStep.Financials, money = false)

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h915dp-xxhdpi")
    fun financialsPersian() = setup("setup-financials-fa", SetupStep.Financials, rtl = true)

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h915dp-xxhdpi")
    fun financialsLabelledPersian() = setup("setup-financials-labelled-fa", SetupStep.Financials, rtl = true, millis = 4_600)

    @Test
    fun defaultApp() = setup("setup-default", SetupStep.Default)

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h915dp-xxhdpi")
    fun defaultPersian() = setup("setup-default-fa", SetupStep.Default, rtl = true)

    @Test
    fun ready() = setup("setup-ready", SetupStep.Default, SetupSystem(canOverlay = true, isDefault = true))

    @Test
    fun card() = snap("setup-card", advanceMillis = 1_500) {
        SetupCard(
            pending = listOf(SetupStep.Popup, SetupStep.Spam),
            onContinue = {},
            onDismiss = {},
            modifier = Modifier.padding(16.dp),
        )
    }
}
