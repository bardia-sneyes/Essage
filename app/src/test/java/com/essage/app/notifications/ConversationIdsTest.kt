package com.essage.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConversationIdsTest {
    @Test
    fun shortcutId_isStablePerThread() {
        assertEquals("thread_42", ConversationIds.shortcutId(42))
        assertEquals(ConversationIds.shortcutId(42), ConversationIds.shortcutId(42))
        assertNotEquals(ConversationIds.shortcutId(42), ConversationIds.shortcutId(43))
    }

    @Test
    fun channelId_differsFromTheSharedChannels() {
        val id = ConversationIds.channelId(7)
        assertEquals("conversation_7", id)
        assertNotEquals(Notifier.CHANNEL_MESSAGES, id)
        assertNotEquals(Notifier.CHANNEL_CODES, id)
    }

    @Test
    fun shortcutId_roundTrips() {
        assertEquals(123456789012L, ConversationIds.threadIdOfShortcut(ConversationIds.shortcutId(123456789012L)))
        assertNull(ConversationIds.threadIdOfShortcut("thread_"))
        assertNull(ConversationIds.threadIdOfShortcut("thread_abc"))
        assertNull(ConversationIds.threadIdOfShortcut("thread_-1"))
        assertNull(ConversationIds.threadIdOfShortcut("conversation_5"))
    }

    @Test
    fun channelId_roundTrips() {
        assertEquals(5L, ConversationIds.threadIdOfChannel(ConversationIds.channelId(5)))
        assertNull(ConversationIds.threadIdOfChannel(Notifier.CHANNEL_MESSAGES))
        assertNull(ConversationIds.threadIdOfChannel("thread_5"))
    }

    @Test
    fun pendingMmsTag_isPerThreadAndNotTheThreadTag() {
        assertEquals("mms_pending:9", ConversationIds.pendingMmsTag(9))
        assertNotEquals(Notifier.TAG_THREAD, ConversationIds.pendingMmsTag(9))
        assertNotEquals(ConversationIds.pendingMmsTag(9), ConversationIds.pendingMmsTag(10))
    }

    @Test
    fun bubbleUri_isDistinctPerThread() {
        assertEquals("essage://bubble/thread/3", ConversationIds.bubbleUri(3))
        assertNotEquals(ConversationIds.bubbleUri(3), ConversationIds.bubbleUri(30))
    }

    @Test
    fun codeTag_keepsTheOldSmsTagAndSeparatesMms() {
        assertEquals(Notifier.TAG_CODE, ConversationIds.codeTag(isMms = false))
        assertNotEquals(ConversationIds.codeTag(false), ConversationIds.codeTag(true))
    }
}
