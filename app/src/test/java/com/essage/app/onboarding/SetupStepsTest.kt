package com.essage.app.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class SetupStepsTest {

    @Test
    fun `nothing is left once the popup can show and a profile was picked`() {
        assertEquals(emptyList<SetupStep>(), pendingSetupSteps(popupOn = true, canOverlay = true, spamChosen = true))
    }

    @Test
    fun `the popup is left while Android won't let it draw`() {
        assertEquals(listOf(SetupStep.Popup), pendingSetupSteps(popupOn = true, canOverlay = false, spamChosen = true))
    }

    @Test
    fun `the popup is left while it is switched off`() {
        assertEquals(listOf(SetupStep.Popup), pendingSetupSteps(popupOn = false, canOverlay = true, spamChosen = true))
    }

    @Test
    fun `both are left in tour order`() {
        assertEquals(
            listOf(SetupStep.Popup, SetupStep.Spam),
            pendingSetupSteps(popupOn = true, canOverlay = false, spamChosen = false),
        )
    }
}
