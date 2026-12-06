package com.essage.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuplicateKeysTest {

    @Test
    fun `same message with differently formatted address is a duplicate`() {
        assertEquals(
            DuplicateKeys.sms("+1 555 010 0199", 1_700_000_000_000, "Hi", 1),
            DuplicateKeys.sms("5550100199", 1_700_000_000_000, "Hi", 1),
        )
    }

    @Test
    fun `any differing field makes it a different message`() {
        val base = DuplicateKeys.sms("5550100199", 1_000, "Hi", 1)
        assertNotEquals(base, DuplicateKeys.sms("5550100198", 1_000, "Hi", 1))
        assertNotEquals(base, DuplicateKeys.sms("5550100199", 1_001, "Hi", 1))
        assertNotEquals(base, DuplicateKeys.sms("5550100199", 1_000, "Hi!", 1))
        assertNotEquals(base, DuplicateKeys.sms("5550100199", 1_000, "Hi", 2))
    }

    @Test
    fun `field boundaries are not ambiguous`() {
        assertNotEquals(DuplicateKeys.sms("1", 23, "x", 1), DuplicateKeys.sms("12", 3, "x", 1))
    }

    @Test
    fun `null and empty body are the same`() {
        assertEquals(DuplicateKeys.sms("1", 1, null, 1), DuplicateKeys.sms("1", 1, "", 1))
    }

    @Test
    fun `mms keys depend on conversation, date, box and message id`() {
        val base = DuplicateKeys.mms("5550100199", 100, 1, "abc")
        assertEquals(base, DuplicateKeys.mms("5550100199", 100, 1, "abc"))
        assertNotEquals(base, DuplicateKeys.mms("5550100198", 100, 1, "abc"))
        assertNotEquals(base, DuplicateKeys.mms("5550100199", 101, 1, "abc"))
        assertNotEquals(base, DuplicateKeys.mms("5550100199", 100, 2, "abc"))
        assertNotEquals(base, DuplicateKeys.mms("5550100199", 100, 1, null))
    }

    @Test
    fun `fnv1a matches the reference value for ASCII`() {
        // FNV-1a 64 of "a" over its UTF-16 bytes (0x61, 0x00).
        var h = -0x340d631b7bdddcdbL
        h = (h xor 0x61) * 0x100000001b3L
        h = (h xor 0x00) * 0x100000001b3L
        assertEquals(h, DuplicateKeys.fnv1a("a"))
    }

    @Test
    fun `duplicate set remembers added keys`() {
        val set = DuplicateSet(listOf(1L))
        assertTrue(1L in set)
        assertFalse(set.add(1L))
        assertTrue(set.add(2L))
        assertEquals(2, set.size)
    }

    @Test
    fun `restore never queues anything for sending`() {
        assertEquals(5, restoredSmsType(4))
        assertEquals(5, restoredSmsType(6))
        assertEquals(1, restoredSmsType(1))
        assertEquals(2, restoredSmsType(2))
        assertEquals(5, restoredMmsBox(4))
        assertEquals(2, restoredMmsBox(2))
    }

    @Test
    fun `fallback thread recipients`() {
        val addresses = listOf(
            MmsAddressRecord("insert-address-token", 137, 106),
            MmsAddressRecord("+1555", 151, 106),
            MmsAddressRecord("+1666", 130, 106),
        )
        assertEquals(listOf("+1555", "+1666"), fallbackThreadAddresses(2, addresses))
        val incoming = listOf(MmsAddressRecord("+1777", 137, 106), MmsAddressRecord("+1555", 151, 106))
        assertEquals(listOf("+1777"), fallbackThreadAddresses(1, incoming))
    }

    @Test
    fun `duplicate set grows past its first table and keeps every key`() {
        val set = DuplicateSet()
        val keys = (0 until 20_000).map { DuplicateKeys.fnv1a("key-$it") } + listOf(0L, Long.MIN_VALUE, Long.MAX_VALUE, -1L)
        keys.forEach { assertTrue(set.add(it)) }
        keys.forEach {
            assertTrue(it in set)
            assertFalse(set.add(it))
        }
        assertEquals(keys.size, set.size)
        assertFalse(12345L in set)
    }

    @Test
    fun `mms text fingerprint tells same second messages apart`() {
        val a = DuplicateKeys.text(listOf("hello"))
        assertEquals(a, DuplicateKeys.text(listOf(null, "hello", "")))
        assertTrue(a != DuplicateKeys.text(listOf("hello!")))
        assertTrue(DuplicateKeys.text(listOf("a", "b")) != DuplicateKeys.text(listOf("ab")))
        assertEquals(DuplicateKeys.text(emptyList()), DuplicateKeys.text(listOf(null)))
    }

    @Test
    fun `attachments over the limit are never read in full`() {
        val bytes = ByteArray(1000) { it.toByte() }
        assertTrue(bytes.contentEquals(readAtMost(bytes.inputStream(), 1000)))
        assertNull(readAtMost(bytes.inputStream(), 999))
        assertEquals(0, readAtMost(ByteArray(0).inputStream(), 10)?.size)
    }
}
