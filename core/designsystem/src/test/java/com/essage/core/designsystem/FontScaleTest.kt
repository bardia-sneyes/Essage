package com.essage.core.designsystem

import com.essage.core.designsystem.theme.MaxFontScale
import com.essage.core.designsystem.theme.combinedFontScale
import org.junit.Assert.assertEquals
import org.junit.Test

class FontScaleTest {
    @Test
    fun defaultStepLeavesTheSystemScaleAlone() {
        assertEquals(1f, combinedFontScale(1f, 1f), 0.0001f)
        assertEquals(1.3f, combinedFontScale(1.3f, 1f), 0.0001f)
    }

    @Test
    fun stepMultipliesOnTopOfTheSystemScale() {
        assertEquals(0.9f, combinedFontScale(1f, 0.9f), 0.0001f)
        assertEquals(1.5f, combinedFontScale(1f, 1.5f), 0.0001f)
        assertEquals(1.15f * 1.3f, combinedFontScale(1.15f, 1.3f), 0.0001f)
        assertEquals(1.3f * 1.5f, combinedFontScale(1.3f, 1.5f), 0.0001f)
    }

    @Test
    fun combinedScaleIsCapped() {
        assertEquals(MaxFontScale, combinedFontScale(2f, 1.5f), 0.0001f)
    }

    @Test
    fun smallestCombinationStaysReadable() {
        assertEquals(0.5f, combinedFontScale(0.5f, 0.9f), 0.0001f)
    }
}
