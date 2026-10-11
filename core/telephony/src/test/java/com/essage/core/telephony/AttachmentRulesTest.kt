package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentRulesTest {

    private val limit = 300 * 1024L

    @Test
    fun picturesAlwaysFitBecauseTheyAreShrunk() {
        assertEquals(AttachmentCheck.Fits, AttachmentRules.check("image/jpeg", 8_000_000, limit))
        assertEquals(AttachmentCheck.Fits, AttachmentRules.check("IMAGE/PNG", 8_000_000, limit))
    }

    @Test
    fun smallFileFits() {
        assertEquals(AttachmentCheck.Fits, AttachmentRules.check("application/pdf", 120_000, limit))
    }

    @Test
    fun fileExactlyAtTheFreeRoomFits() {
        val free = limit - AttachmentRules.OVERHEAD_BYTES
        assertEquals(AttachmentCheck.Fits, AttachmentRules.check("audio/amr", free, limit))
        assertEquals(
            AttachmentCheck.TooLarge(free + 1, free),
            AttachmentRules.check("audio/amr", free + 1, limit),
        )
    }

    @Test
    fun largeVideoIsTooLarge() {
        val result = AttachmentRules.check("video/mp4", 4_000_000, limit)
        assertTrue(result is AttachmentCheck.TooLarge)
        result as AttachmentCheck.TooLarge
        assertEquals(4_000_000, result.sizeBytes)
        assertEquals(limit - AttachmentRules.OVERHEAD_BYTES, result.limitBytes)
    }

    @Test
    fun unknownSizeIsLeftToTheSender() {
        assertEquals(AttachmentCheck.Fits, AttachmentRules.check("application/zip", null, limit))
    }

    @Test
    fun alreadyAttachedFilesShrinkTheRoom() {
        val attached = AttachmentRules.attachedBytes(listOf("application/pdf" to 200_000L, "image/jpeg" to 5_000_000L))
        assertEquals(200_000L + AttachmentRules.PICTURE_ESTIMATE_BYTES, attached)
        val result = AttachmentRules.check("text/x-vcard", 60_000, limit, attached)
        assertTrue(result is AttachmentCheck.TooLarge)
        assertEquals(AttachmentCheck.Fits, AttachmentRules.check("text/x-vcard", 1_000, limit, attached))
    }

    @Test
    fun fullMessageLeavesNoRoomButNeverNegative() {
        val result = AttachmentRules.check("audio/amr", 10, limit, attachedBytes = 2 * limit)
        assertEquals(AttachmentCheck.TooLarge(10, 0), result)
    }

    @Test
    fun voiceNoteLengthFollowsTheLimit() {
        val small = 200 * 1024L
        assertEquals((small - AttachmentRules.OVERHEAD_BYTES).toInt() / 1_600, AttachmentRules.maxVoiceSeconds(small))
        assertEquals(180, AttachmentRules.maxVoiceSeconds(limit))
        assertEquals(180, AttachmentRules.maxVoiceSeconds(10_000_000))
        assertEquals(0, AttachmentRules.maxVoiceSeconds(limit, attachedBytes = limit))
    }
}
