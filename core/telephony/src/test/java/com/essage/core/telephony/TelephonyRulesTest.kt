package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelephonyRulesTest {

    @Test
    fun replaceTypePidsAreOnly41To47() {
        assertFalse(SmsRules.isReplaceType(0x00))
        assertFalse(SmsRules.isReplaceType(0x40))
        assertTrue(SmsRules.isReplaceType(0x41))
        assertTrue(SmsRules.isReplaceType(0x47))
        assertFalse(SmsRules.isReplaceType(0x48))
    }

    @Test
    fun effectiveSimPrefersTheRequestedThenTheDefaultThenTheOnlySim() {
        assertEquals(3, SmsRules.effectiveSubscriptionId(3, 5, listOf(3, 5)))
        assertEquals(5, SmsRules.effectiveSubscriptionId(-1, 5, listOf(3, 5)))
        assertEquals(7, SmsRules.effectiveSubscriptionId(-1, -1, listOf(7)))
        assertEquals(-1, SmsRules.effectiveSubscriptionId(-1, -1, listOf(3, 5)))
        assertEquals(-1, SmsRules.effectiveSubscriptionId(-1, -1, emptyList()))
    }

    @Test
    fun lateSentResultMayOverrideOnlyASweepFailure() {
        val selection = OutboxRules.sentUpdateSelection("type", "error_code")
        assertEquals("(type != ${SmsType.FAILED} OR error_code = ${OutboxRules.SWEEP_ERROR_CODE})", selection)
    }

    @Test
    fun downloadIsRetriedOnceWhileTheNotificationLives() {
        val now = 1_000_000L
        assertEquals(DownloadTimeoutAction.RETRY, downloadTimeoutAction(0, now + 3600, now))
        assertEquals(DownloadTimeoutAction.RETRY, downloadTimeoutAction(0, 0L, now)) // expiry unknown
        assertEquals(DownloadTimeoutAction.GIVE_UP, downloadTimeoutAction(1, now + 3600, now))
    }

    @Test
    fun noRetryWhenTheNotificationExpiresBeforeAnotherTimeout() {
        val now = 1_000_000L
        assertEquals(DownloadTimeoutAction.GIVE_UP, downloadTimeoutAction(0, now + 60, now))
        assertEquals(DownloadTimeoutAction.GIVE_UP, downloadTimeoutAction(0, now - 1, now))
    }

    private val limits = MmsLimits(maxMessageBytes = 300 * 1024, maxImageWidth = 1600, maxImageHeight = 1600)

    @Test
    fun budgetIsSharedOnlyBetweenPicturesAfterOtherFiles() {
        val noFiles = MmsMedia.budgetPerAttachment(limits, textBytes = 0, imageCount = 2)
        val withFile = MmsMedia.budgetPerAttachment(limits, textBytes = 0, imageCount = 2, fixedBytes = 100 * 1024)
        assertEquals((300 * 1024 - 8 * 1024) / 2, noFiles)
        assertEquals((200 * 1024 - 8 * 1024) / 2, withFile)
    }

    @Test
    fun budgetHasAFloorAndNoPicturesDoesNotDivideByZero() {
        assertEquals(16 * 1024, MmsMedia.budgetPerAttachment(limits, 0, 3, fixedBytes = 290 * 1024))
        assertTrue(MmsMedia.budgetPerAttachment(limits, 10, 0) > 0)
    }

    @Test
    fun nextScaleFollowsTheByteRatio() {
        // Twice the budget: sides shrink to about 1/sqrt(2) with a margin.
        assertEquals(0.636f, MmsMedia.nextScale(200_000, 100_000), 0.01f)
        // Barely over: still steps down a little.
        assertEquals(0.8955f, MmsMedia.nextScale(101_000, 100_000), 0.001f)
        // Far over: never below the floor.
        assertEquals(0.3f, MmsMedia.nextScale(10_000_000, 100_000), 0.001f)
        assertEquals(0.7f, MmsMedia.nextScale(Int.MAX_VALUE, 100_000), 0.001f)
    }
}
