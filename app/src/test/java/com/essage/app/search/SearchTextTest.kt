package com.essage.app.search

import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.SearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTextTest {
    @Test
    fun rangesAreCaseInsensitiveAndNonOverlapping() {
        assertEquals(listOf(0..2, 8..10), SearchText.ranges("Pay xx  pay", "PAY"))
        assertEquals(listOf(0..1, 2..3), SearchText.ranges("aaaa", "aa"))
    }

    @Test
    fun rangesFindEveryOccurrence() {
        assertEquals(listOf(0..2, 4..6, 11..13), SearchText.ranges("Pay paypal PAY", "pay"))
    }

    @Test
    fun blankOrLongerQueryMatchesNothing() {
        assertTrue(SearchText.ranges("hello", "  ").isEmpty())
        assertTrue(SearchText.ranges("hi", "hello").isEmpty())
    }

    @Test
    fun queryIsTrimmed() {
        assertEquals(listOf(6..10), SearchText.ranges("hello world", " world "))
    }

    @Test
    fun wildcardCharactersAreLiteral() {
        assertEquals(listOf(3..5), SearchText.ranges("50 % off", "% o"))
        assertEquals(listOf(2..3), SearchText.ranges("a_b_", "b_"))
    }

    @Test
    fun shortTextIsKeptWhole() {
        val excerpt = SearchText.excerpt("Your code is 1234", "code")
        assertEquals("Your code is 1234", excerpt.text)
        assertEquals(listOf(5..8), excerpt.matches)
    }

    @Test
    fun longTextIsWindowedAroundTheMatch() {
        val text = "x".repeat(200) + " parcel arrives tomorrow " + "y".repeat(200)
        val excerpt = SearchText.excerpt(text, "parcel", maxChars = 60, leadIn = 10)
        assertTrue(excerpt.text.startsWith(SearchText.ELLIPSIS))
        assertTrue(excerpt.text.endsWith(SearchText.ELLIPSIS))
        val match = excerpt.matches.single()
        assertEquals("parcel", excerpt.text.substring(match.first, match.last + 1))
    }

    @Test
    fun excerptFlattensLineBreaks() {
        val excerpt = SearchText.excerpt("line one\nline two", "two")
        assertEquals("line one line two", excerpt.text)
        assertEquals(listOf(14..16), excerpt.matches)
    }

    @Test
    fun excerptWithoutMatchShowsTheStart() {
        val text = "a".repeat(300)
        val excerpt = SearchText.excerpt(text, "zzz", maxChars = 50)
        assertEquals("a".repeat(50) + SearchText.ELLIPSIS, excerpt.text)
        assertTrue(excerpt.matches.isEmpty())
    }

    @Test
    fun matchNearTheEndStillFits() {
        val text = "b".repeat(300) + "needle"
        val excerpt = SearchText.excerpt(text, "needle", maxChars = 40)
        val match = excerpt.matches.single()
        assertEquals("needle", excerpt.text.substring(match.first, match.last + 1))
        assertTrue(excerpt.text.length <= 40 + 2)
    }

    @Test
    fun groupsByThreadNewestFirst() {
        val hits = listOf(
            hit(threadId = 1, id = 1, date = 100),
            hit(threadId = 2, id = 2, date = 300),
            hit(threadId = 1, id = 3, date = 200),
        )
        val groups = SearchText.group(hits)
        assertEquals(listOf(2L, 1L), groups.map { it.threadId })
        assertEquals(listOf(3L, 1L), groups[1].hits.map { it.message.id })
    }

    @Test
    fun conversationsMatchByNameAndDigits() {
        val ada = conversation(1, Recipient("+1 (555) 0100", "Ada Lovelace", null))
        val bank = conversation(2, Recipient("BANK-ALERT", null, null))
        val all = listOf(ada, bank)
        assertEquals(listOf(ada), SearchText.matchConversations(all, "love"))
        assertEquals(listOf(ada), SearchText.matchConversations(all, "555 01"))
        assertEquals(listOf(bank), SearchText.matchConversations(all, "bank"))
        assertTrue(SearchText.matchConversations(all, "12").isEmpty())
        assertTrue(SearchText.matchConversations(all, " ").isEmpty())
    }

    @Test
    fun numbersMatchLocalFormatAndPersianDigits() {
        val ali = conversation(1, Recipient("+98 912 345 6789", null, null))
        val all = listOf(ali)
        assertEquals(listOf(ali), SearchText.matchConversations(all, "0912 345 6789"))
        assertEquals(listOf(ali), SearchText.matchConversations(all, "۰۹۱۲ ۳۴۵ ۶۷۸۹"))
        assertEquals(listOf(ali), SearchText.matchConversations(all, "٠٩١٢٣٤٥"))
        assertTrue(SearchText.matchConversations(all, "0913 345 6789").isEmpty())
    }

    @Test
    fun rangesFoldArabicAndPersianSpellings() {
        // Arabic yeh and kaf in the text, Persian ones typed (and the other way round).
        assertEquals(listOf(0..3), SearchText.ranges("كتاب علي", "کتاب"))
        assertEquals(listOf(5..7), SearchText.ranges("كتاب علي", "علی"))
        assertEquals(listOf(6..9), SearchText.ranges("code: ۱۲۳۴", "1234"))
        assertEquals(listOf(6..9), SearchText.ranges("code: 1234", "۱۲۳۴"))
    }

    @Test
    fun rangesSpanAZeroWidthJoinerInsideTheMatch() {
        val text = "ما می\u200Cخواهیم رفت"
        val range = SearchText.ranges(text, "میخواهیم").single()
        assertEquals("می\u200Cخواهیم", text.substring(range.first, range.last + 1))
        // And a joiner typed in the query matches text without one.
        assertEquals(listOf(3..10), SearchText.ranges("ما میخواهیم", "می\u200Cخواهیم"))
    }

    @Test
    fun excerptHighlightsFoldedMatches() {
        val excerpt = SearchText.excerpt("سلام علي جان", "علی")
        assertEquals("علي", excerpt.text.substring(excerpt.matches.single().first, excerpt.matches.single().last + 1))
    }

    @Test
    fun conversationsMatchFoldedNames() {
        val ali = conversation(1, Recipient("+15550100", "علي كريمي", null))
        assertEquals(listOf(ali), SearchText.matchConversations(listOf(ali), "علی کریمی"))
        assertEquals(listOf(ali), SearchText.matchConversations(listOf(ali), "کریمی"))
    }

    private fun hit(threadId: Long, id: Long, date: Long) = SearchHit(
        threadId = threadId,
        message = Message(
            id = id,
            threadId = threadId,
            address = "",
            body = "body",
            dateMillis = date,
            direction = Direction.Incoming,
            status = MessageStatus.Received,
            read = true,
            isMms = false,
            subscriptionId = -1,
        ),
        title = "Thread $threadId",
    )

    private fun conversation(threadId: Long, recipient: Recipient) = Conversation(
        threadId = threadId,
        recipients = listOf(recipient),
        snippet = "",
        dateMillis = 0,
        unreadCount = 0,
    )
}
