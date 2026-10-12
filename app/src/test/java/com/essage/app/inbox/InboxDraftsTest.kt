package com.essage.app.inbox

import com.essage.core.data.Draft
import com.essage.core.data.ParticipantKey
import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InboxDraftsTest {

    private fun item(id: Long, address: String, date: Long) = InboxItem(
        conversation = Conversation(id, listOf(Recipient(address, null, null)), "last", date, 0),
        code = null,
        category = MessageCategory.Personal,
    )

    private fun draft(threadId: Long, address: String, text: String, at: Long) =
        Draft(threadId, ParticipantKey.of(listOf(address)), listOf(address), text, at)

    @Test
    fun aNewerDraftMovesItsRowUpAndShowsItsTime() {
        val items = listOf(item(1, "+15550100001", 300), item(2, "+15550100002", 200), item(3, "+15550100003", 100))
        val result = InboxDrafts.attach(items, listOf(draft(3, "+15550100003", "almost done", 400)), resort = true)
        assertEquals(listOf(3L, 1L, 2L), result.map { it.threadId })
        assertEquals("almost done", result.first().draft)
        assertEquals(400L, result.first().sortMillis)
    }

    @Test
    fun anOlderDraftKeepsTheRowWhereItIs() {
        val items = listOf(item(1, "+15550100001", 300), item(2, "+15550100002", 200))
        val result = InboxDrafts.attach(items, listOf(draft(2, "+15550100002", "old", 50)), resort = true)
        assertEquals(listOf(1L, 2L), result.map { it.threadId })
        assertEquals(200L, result[1].sortMillis)
    }

    @Test
    fun draftsFollowTheParticipantsOntoARecreatedThread() {
        val result = InboxDrafts.attach(listOf(item(8, "+15550100001", 10)), listOf(draft(1, "+1 555 010 0001", "hi", 5)), resort = false)
        assertEquals("hi", result.single().draft)
    }

    @Test
    fun noDraftsClearsStaleOnes() {
        val stale = item(1, "+15550100001", 10).copy(draft = "x", draftMillis = 1)
        assertNull(InboxDrafts.attach(listOf(stale), emptyList(), resort = true).single().draft)
    }

    @Test
    fun aDraftToANumberNeverTextedGetsItsOwnRow() {
        val listed = listOf(item(1, "+15550100001", 10))
        val orphans = InboxDrafts.orphans(
            drafts = listOf(draft(1, "+15550100001", "listed", 5), draft(9, "+15550100009", "new number", 20)),
            listed = listed,
        ) { Recipient(it, "Neo", null) }
        assertEquals(listOf(9L), orphans.map { it.threadId })
        assertEquals("Neo", orphans.single().conversation.title)
        assertEquals("new number", orphans.single().draft)
    }
}
