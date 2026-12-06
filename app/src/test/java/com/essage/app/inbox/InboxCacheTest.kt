package com.essage.app.inbox

import com.essage.app.compose.NewMessageViewModel
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.ThreadSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InboxCacheTest {
    private val sample = ThreadSample(incoming = listOf("hello", "hi"), hasOutgoing = true)

    private fun conversation(id: Long, date: Long, vararg people: Recipient) =
        Conversation(id, people.toList(), "snippet", date, 0)

    @Test
    fun rulesAreComparedByVersionNotIdentity() {
        val cache = ClassificationCache()
        val c = conversation(1, 100, Recipient("+15550101", null, null))
        cache.put(c, 3L, Classification(null, MessageCategory.Personal))
        assertNotNull(cache.peek(c, 3L))
        assertNull(cache.peek(c, 4L))
    }

    @Test
    fun theSampleOutlivesAChangeOfRules() {
        val cache = ClassificationCache()
        val c = conversation(1, 100, Recipient("+15550101", null, null))
        cache.put(c, 1L, Classification(null, MessageCategory.Personal), sample)
        // New rules: the result is stale, the reading of the thread is not.
        assertNull(cache.peek(c, 2L))
        assertEquals(sample, cache.sample(c))
        // A newer message needs a new reading.
        assertNull(cache.sample(c.copy(dateMillis = 200)))
        // A stand-in judged from the latest message alone has none.
        cache.seed(c.copy(dateMillis = 300), Classification(null, MessageCategory.Promotion))
        assertNull(cache.sample(c.copy(dateMillis = 300)))
    }

    @Test
    fun aStandInNeverReplacesARealResultOrItsSample() {
        val cache = ClassificationCache()
        val c = conversation(1, 100, Recipient("+15550101", null, null))
        cache.put(c, 1L, Classification(null, MessageCategory.Alert), sample)
        cache.seed(c, Classification(null, MessageCategory.Promotion))
        assertEquals(sample, cache.sample(c))
        assertEquals(MessageCategory.Alert, cache.peek(c, 1L)?.category)
    }

    @Test
    fun recentsAreEveryoneOnceNewestFirst() {
        val ana = Recipient("+15550101", "Ana", null)
        val ben = Recipient("+15550102", null, null)
        val lists = InboxLists(
            pinned = listOf(InboxItem(conversation(1, 100, ana), null, MessageCategory.Personal, isPinned = true)),
            inbox = listOf(
                InboxItem(conversation(2, 500, ben), null, MessageCategory.Personal),
                InboxItem(conversation(3, 300, ana, ben), null, MessageCategory.Personal),
            ),
            archived = listOf(InboxItem(conversation(4, 400, Recipient("SHOP", null, null)), null, MessageCategory.Promotion)),
        )
        assertEquals(listOf(ben, Recipient("SHOP", null, null), ana), NewMessageViewModel.recentsOf(lists))
    }
}
