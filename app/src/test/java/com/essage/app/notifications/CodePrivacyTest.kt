package com.essage.app.notifications

import com.essage.app.settings.NotificationPreview
import org.junit.Assert.assertEquals
import org.junit.Test

class CodePrivacyTest {
    private fun of(preview: NotificationPreview, appLock: Boolean = false, hideOnLock: Boolean = false) =
        CodePrivacy.of(preview, appLock, hideOnLock)

    @Test
    fun nothingHiddenByDefault() {
        assertEquals(CodePrivacy.SHOW, of(NotificationPreview.Show))
    }

    @Test
    fun hideOnLockScreenOnlyMasksTheLockScreen() {
        val expected = CodePrivacy(maskOnLockScreen = true, maskInShade = false, maskOnHomeScreen = false)
        assertEquals(expected, of(NotificationPreview.Show, hideOnLock = true))
        assertEquals(expected, of(NotificationPreview.HideOnLockScreen))
    }

    @Test
    fun appLockMasksTheLockScreenAndTheHomeScreen() {
        assertEquals(CodePrivacy(maskOnLockScreen = true, maskInShade = false, maskOnHomeScreen = true), of(NotificationPreview.Show, appLock = true))
    }

    @Test
    fun hiddenPreviewsMaskEverySurface() {
        val all = CodePrivacy(maskOnLockScreen = true, maskInShade = true, maskOnHomeScreen = true)
        assertEquals(all, of(NotificationPreview.Hide))
        assertEquals(all, of(NotificationPreview.Hide, appLock = true, hideOnLock = true))
    }
}
