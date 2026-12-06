package com.essage.core.designsystem

import com.essage.core.designsystem.theme.DarkEssageColors
import com.essage.core.designsystem.theme.LightEssageColors
import com.essage.core.designsystem.theme.lerpEssageColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeColorsTest {

    @Test
    fun atRest_returnsTheExactSet() {
        assertSame(LightEssageColors, lerpEssageColors(LightEssageColors, DarkEssageColors, 0f, isDark = false))
        assertSame(DarkEssageColors, lerpEssageColors(LightEssageColors, DarkEssageColors, 1f, isDark = true))
    }

    @Test
    fun midway_blendsRolesAndSwitchesTheRestAtOnce() {
        val mid = lerpEssageColors(LightEssageColors, DarkEssageColors, 0.5f, isDark = true)
        assertNotEquals(LightEssageColors.background, mid.background)
        assertNotEquals(DarkEssageColors.background, mid.background)
        assertNotEquals(LightEssageColors.contentSubtle, mid.contentSubtle)
        assertTrue(mid.isDark)
        assertEquals(DarkEssageColors.glowStart, mid.glowStart)
        assertEquals(DarkEssageColors.scrim, mid.scrim)
    }

    @Test
    fun leavingDark_keepsTheLightSwitchedValues() {
        val mid = lerpEssageColors(LightEssageColors, DarkEssageColors, 0.5f, isDark = false)
        assertTrue(!mid.isDark)
        assertEquals(LightEssageColors.shadow, mid.shadow)
        assertEquals(LightEssageColors.glowMid, mid.glowMid)
    }
}
