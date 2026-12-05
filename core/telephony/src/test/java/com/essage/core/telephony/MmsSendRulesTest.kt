package com.essage.core.telephony

import java.io.ByteArrayInputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MmsSendRulesTest {

    private val isOwn = { address: String -> address == "+100" }

    @Test
    fun ownNumberIsDroppedFromAGroup() {
        assertEquals(listOf("+200", "+300"), outgoingRecipients(listOf("+100", " +200", "+300", "+200"), isOwn))
    }

    @Test
    fun noteToSelfKeepsTheOnlyRecipient() {
        assertEquals(listOf("+100"), outgoingRecipients(listOf("+100"), isOwn))
    }

    @Test
    fun blankAddressesLeaveNoRecipients() {
        assertEquals(emptyList<String>(), outgoingRecipients(listOf("", "  "), isOwn))
    }

    @Test
    fun readCappedReturnsFilesUpToTheCap() {
        val data = ByteArray(20_000) { it.toByte() }
        assertArrayEquals(data, MmsMedia.readCapped(ByteArrayInputStream(data), data.size))
        assertNotNull(MmsMedia.readCapped(ByteArrayInputStream(ByteArray(0)), 10))
    }

    @Test
    fun readCappedGivesUpOnceOverTheCap() {
        assertNull(MmsMedia.readCapped(ByteArrayInputStream(ByteArray(20_001)), 20_000))
    }
}
