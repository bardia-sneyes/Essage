package com.essage.app.otp

import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeCleanupSelectionTest {
    private val now = 10_000_000_000L
    private val hour = 60 * 60_000L

    private fun msg(id: Long, body: String, ageMillis: Long, direction: Direction = Direction.Incoming, mms: Boolean = false) = Message(
        id = id, threadId = 1, address = "BANK", body = body, dateMillis = now - ageMillis,
        direction = direction, status = MessageStatus.Received, read = true, isMms = mms, subscriptionId = -1,
    )

    private val isCode: (Message) -> Boolean = { m ->
        OtpDetector.detect(m.body, m.address)?.let { it.confidence >= OtpDetector.POPUP_THRESHOLD } == true
    }

    private val code = "Your verification code is 482913"
    private val chat = "see you at 7, bring the 2024 photos"

    @Test
    fun offSelectsNothing() {
        assertTrue(CodeCleanupSelection.select(listOf(msg(1, code, 99 * hour)), now, 0L, isCode).isEmpty())
    }

    @Test
    fun deletesOnlyCodesOlderThanTheLimit() {
        val messages = listOf(
            msg(1, code, 2 * hour),
            msg(2, code, 30 * 60_000L),
            msg(3, chat, 5 * hour),
        )
        assertEquals(listOf(1L), CodeCleanupSelection.select(messages, now, hour, isCode).map { it.id })
    }

    @Test
    fun theLimitItselfIsKeptUntilItPasses() {
        assertTrue(CodeCleanupSelection.select(listOf(msg(1, code, hour)), now, hour, isCode).isEmpty())
        assertEquals(1, CodeCleanupSelection.select(listOf(msg(1, code, hour + 1)), now, hour, isCode).size)
    }

    @Test
    fun neverTouchesSentOrMmsMessages() {
        val messages = listOf(
            msg(1, code, 3 * hour, direction = Direction.Outgoing),
            msg(2, code, 3 * hour, mms = true),
        )
        assertTrue(CodeCleanupSelection.select(messages, now, hour, isCode).isEmpty())
    }

    @Test
    fun starredCodesAreKept() {
        val messages = listOf(msg(1, code, 3 * hour), msg(2, code, 3 * hour))
        val kept = CodeCleanupSelection.select(messages, now, hour, isCode, isStarred = { it.id == 2L })
        assertEquals(listOf(1L), kept.map { it.id })
    }
}
