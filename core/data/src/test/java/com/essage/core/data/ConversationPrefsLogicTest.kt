package com.essage.core.data

import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationPrefsLogicTest {
    private val logic = ConversationPrefsLogic
    private val day = 24L * 60 * 60 * 1000

    private fun conversation(id: Long, date: Long, vararg addresses: String) = Conversation(
        threadId = id,
        recipients = addresses.map { Recipient(it, null, null) },
        snippet = "",
        dateMillis = date,
        unreadCount = 0,
    )

    @Test
    fun `pin and archive exclude each other`() {
        var e = logic.pin(emptyList(), 1, "a", now = 10)
        assertEquals(10L, e.single().pinnedAtMillis)
        e = logic.archive(e, 1, "a", now = 20)
        assertNull(e.single().pinnedAtMillis)
        assertEquals(20L, e.single().archivedAtMillis)
        e = logic.pin(e, 1, "a", now = 30)
        assertNull(e.single().archivedAtMillis)
    }

    @Test
    fun `pinning twice keeps the first pin time`() {
        val e = logic.pin(logic.pin(emptyList(), 1, "a", 10), 1, "a", 99)
        assertEquals(10L, e.single().pinnedAtMillis)
    }

    @Test
    fun `clearing the last flag removes the entry`() {
        val e = logic.unpin(logic.pin(emptyList(), 1, "a", 10), 1)
        assertTrue(e.isEmpty())
        assertTrue(logic.unmute(emptyList(), 5).isEmpty())
    }

    @Test
    fun `state follows a re-created thread with the same participants`() {
        val stored = logic.mute(logic.pin(emptyList(), 1, "5550100199", 10), 1, "5550100199", MUTED_FOREVER)
        val threads = listOf(ThreadInfo(threadId = 7, participantKey = "5550100199", dateMillis = 5))
        val result = logic.reconcile(stored, threads, now = 100)
        val entry = result.single()
        assertEquals(7L, entry.threadId)
        assertEquals(10L, entry.pinnedAtMillis)
        assertNull(entry.orphanedAtMillis)
    }

    @Test
    fun `reused thread id with other participants does not inherit state`() {
        val stored = logic.pin(emptyList(), 1, "111", 10)
        val threads = listOf(ThreadInfo(1, "222", 5))
        val entry = logic.reconcile(stored, threads, now = 100).single()
        assertEquals(-1L, entry.threadId)
        assertEquals(100L, entry.orphanedAtMillis)
        val organized = logic.organize(listOf(conversation(1, 5, "222")), listOf(entry), 100)
        assertTrue(organized.pinned.isEmpty())
    }

    @Test
    fun `orphans are pruned after the grace period`() {
        val stored = logic.pin(emptyList(), 1, "111", 10)
        val threads = listOf(ThreadInfo(2, "222", 5))
        val first = logic.reconcile(stored, threads, now = 1_000)
        assertEquals(1, first.size)
        val later = logic.reconcile(first, threads, now = 1_000 + ConversationPrefsLogic.ORPHAN_GRACE_MILLIS)
        assertEquals(1, later.size)
        val gone = logic.reconcile(later, threads, now = 1_001 + ConversationPrefsLogic.ORPHAN_GRACE_MILLIS)
        assertTrue(gone.isEmpty())
    }

    @Test
    fun `expired mutes are cleared`() {
        val stored = logic.mute(emptyList(), 1, "111", until = 50)
        assertTrue(logic.isMuted(stored, 1, null, now = 49))
        assertFalse(logic.isMuted(stored, 1, null, now = 50))
        assertTrue(logic.reconcile(stored, listOf(ThreadInfo(1, "111", 0)), now = 60).isEmpty())
    }

    @Test
    fun `newer message brings an archived conversation back unless muted`() {
        val archived = logic.archive(emptyList(), 1, "111", now = 100)
        val back = logic.reconcile(archived, listOf(ThreadInfo(1, "111", dateMillis = 200)), now = 300)
        assertTrue(back.isEmpty())

        val stays = logic.reconcile(archived, listOf(ThreadInfo(1, "111", dateMillis = 50)), now = 300)
        assertEquals(100L, stays.single().archivedAtMillis)

        val mutedArchived = logic.mute(archived, 1, "111", MUTED_FOREVER)
        val stillArchived = logic.reconcile(mutedArchived, listOf(ThreadInfo(1, "111", dateMillis = 200)), now = 300)
        assertEquals(100L, stillArchived.single().archivedAtMillis)
    }

    @Test
    fun `restored entry merges with local entry of the same conversation`() {
        val local = logic.mute(emptyList(), 3, "111", until = 500)
        val restored = PrefEntry(threadId = -1, participantKey = "111", pinnedAtMillis = 5, orphanedAtMillis = 1)
        val merged = logic.reconcile(local + restored, listOf(ThreadInfo(3, "111", 0)), now = 10).single()
        assertEquals(3L, merged.threadId)
        assertEquals(5L, merged.pinnedAtMillis)
        assertEquals(500L, merged.mutedUntilMillis)
    }

    @Test
    fun `mute lookup falls back to the sender for a new thread`() {
        val stored = logic.mute(emptyList(), 1, ParticipantKey.of(listOf("+1 555 010 0199")), MUTED_FOREVER)
        assertTrue(logic.isMuted(stored, threadId = 42, address = "5550100199", now = 0))
        assertFalse(logic.isMuted(stored, threadId = 42, address = "5550100100", now = 0))
        assertFalse(logic.isMuted(stored, threadId = 42, address = null, now = 0))
    }

    @Test
    fun `muting one person does not mute a group they post in`() {
        val stored = logic.mute(emptyList(), 1, ParticipantKey.of(listOf("5550100199")), MUTED_FOREVER)
        val group = listOf("5550100199", "5550100200")
        assertFalse(logic.isMuted(stored, threadId = 42, address = "5550100199", now = 0, recipients = group))
        // The one-to-one thread itself, re-created under a new id, still matches.
        assertTrue(logic.isMuted(stored, 42, "5550100199", now = 0, recipients = listOf("+1 555 010 0199")))
    }

    @Test
    fun `a re-created group thread is matched by its members`() {
        val group = listOf("5550100199", "5550100200")
        val stored = logic.mute(emptyList(), 1, ParticipantKey.of(group), MUTED_FOREVER)
        assertTrue(logic.isMuted(stored, 42, "5550100200", now = 0, recipients = group.reversed()))
        assertFalse(logic.isMuted(stored, 42, "5550100200", now = 0))
    }

    @Test
    fun `organize splits and orders`() {
        var e = logic.pin(emptyList(), 3, "c", now = 20)
        e = logic.pin(e, 1, "a", now = 10)
        e = logic.archive(e, 2, "b", now = 5)
        e = logic.mute(e, 4, "d", MUTED_FOREVER)
        val list = listOf(
            conversation(4, 400, "d"),
            conversation(3, 300, "c"),
            conversation(2, 200, "b"),
            conversation(1, 100, "a"),
        )
        val organized = logic.organize(list, e, now = 0)
        assertEquals(listOf(1L, 3L), organized.pinned.map { it.threadId })
        assertEquals(listOf(4L), organized.inbox.map { it.threadId })
        assertTrue(organized.inbox.single().isMuted)
        assertEquals(listOf(2L), organized.archived.map { it.threadId })
    }

    @Test
    fun `thread info uses the participant key of all recipients`() {
        val info = conversation(9, 1, "+15550100199", "BOB@x.org").toThreadInfo()
        assertEquals("5550100199,bob@x.org", info.participantKey)
    }

    @Test
    fun `restore adds unknown conversations as orphans and counts them`() {
        val out = logic.restore(
            current = emptyList(),
            restored = listOf(PrefEntry(9, "a", pinnedAtMillis = 5), PrefEntry(-1, "", pinnedAtMillis = 5), PrefEntry(-1, "b")),
            now = 100,
        )
        assertEquals(1, out.changed)
        assertEquals(PrefEntry(-1, "a", pinnedAtMillis = 5, orphanedAtMillis = 100), out.entries.single())
    }

    @Test
    fun `restore merges flags into an existing conversation instead of skipping it`() {
        val current = listOf(PrefEntry(3, "a", mutedUntilMillis = 500, name = "Mine"))
        val out = logic.restore(current, listOf(PrefEntry(-1, "a", pinnedAtMillis = 7, mutedUntilMillis = 900, name = "Theirs")), now = 100)
        assertEquals(1, out.changed)
        assertEquals(PrefEntry(3, "a", pinnedAtMillis = 7, mutedUntilMillis = 900, name = "Mine"), out.entries.single())
    }

    @Test
    fun `restore counts only entries that changed`() {
        val current = listOf(PrefEntry(3, "a", pinnedAtMillis = 7))
        val out = logic.restore(current, listOf(PrefEntry(-1, "a", pinnedAtMillis = 7), PrefEntry(-1, "a", pinnedAtMillis = 9)), now = 100)
        assertEquals(0, out.changed)
        assertEquals(current, out.entries)
    }

    @Test
    fun `restore drops mutes that already ended`() {
        val out = logic.restore(emptyList(), listOf(PrefEntry(-1, "a", mutedUntilMillis = 50), PrefEntry(-1, "b", pinnedAtMillis = 1, mutedUntilMillis = 50)), now = 100)
        assertEquals(1, out.changed)
        assertEquals(PrefEntry(-1, "b", pinnedAtMillis = 1, orphanedAtMillis = 100), out.entries.single())
    }

    @Test
    fun `restoring a pin over a local archive leaves it pinned only`() {
        val out = logic.restore(listOf(PrefEntry(3, "a", archivedAtMillis = 40)), listOf(PrefEntry(-1, "a", pinnedAtMillis = 7)), now = 100)
        assertEquals(PrefEntry(3, "a", pinnedAtMillis = 7), out.entries.single())
    }
}
