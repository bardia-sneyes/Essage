package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ProviderReadTest {
    private fun row(id: Long, type: Int, address: String?) = MmsAddrRow(id, type, address)

    @Test
    fun `incoming mms shows its sender and outgoing its first recipient`() {
        val rows = listOf(
            row(1, MmsAddrColumns.TYPE_FROM, "+15550100"),
            row(1, MmsAddrColumns.TYPE_TO, "+15550199"),
            row(2, MmsAddrColumns.TYPE_FROM, MmsAddrColumns.INSERT_ADDRESS_TOKEN),
            row(2, MmsAddrColumns.TYPE_TO, "+15550101"),
            row(2, MmsAddrColumns.TYPE_TO, "+15550102"),
        )
        val result = mmsAddressesByMessage(rows, mapOf(1L to Direction.Incoming, 2L to Direction.Outgoing))
        assertEquals(mapOf(1L to "+15550100", 2L to "+15550101"), result)
    }

    @Test
    fun `messages without a usable address or direction are left out`() {
        val rows = listOf(
            row(1, MmsAddrColumns.TYPE_FROM, null),
            row(2, MmsAddrColumns.TYPE_FROM, ""),
            row(3, MmsAddrColumns.TYPE_FROM, "+15550103"),
        )
        val result = mmsAddressesByMessage(rows, mapOf(1L to Direction.Incoming, 2L to Direction.Incoming))
        assertEquals(emptyMap<Long, String>(), result)
    }

    @Test
    fun `placeholders match the count`() {
        assertEquals("", sqlPlaceholders(0))
        assertEquals("?", sqlPlaceholders(1))
        assertEquals("?,?,?", sqlPlaceholders(3))
    }

    @Test
    fun `retry waits grow and stop at the cap`() {
        assertEquals(1_000L, retryDelayMillis(0))
        assertEquals(2_000L, retryDelayMillis(1))
        assertEquals(30_000L, retryDelayMillis(5))
        assertEquals(30_000L, retryDelayMillis(500))
        assertEquals(1_000L, retryDelayMillis(-3))
    }

    @Test
    fun `saved numbers are grouped by their tail`() {
        val index = indexByTail(
            listOf(
                SavedNumber("0912 123 4567", "+989121234567", "Ali", null),
                SavedNumber("12345", null, "Short", null),
                SavedNumber("+1 415 555 0123", null, "Sam", "content://photo"),
            ),
        )
        assertEquals(listOf("Ali"), index["1234567"]?.map { it.name })
        assertEquals(listOf("Sam"), index["5550123"]?.map { it.name })
        assertNull(index["12345"])
        assertNotNull(index["1234567"])
        assertEquals(2, index.size)
    }
}
