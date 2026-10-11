package com.essage.app.inbox

import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamFilter
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxClassifierTest {
    private val fakeDetector: (String, String?) -> OtpMatch? = { body, _ ->
        Regex("\\b\\d{6}\\b").find(body)?.let { OtpMatch(it.value, if ("code" in body) 0.9f else 0.3f, it.range.first, it.range.last + 1) }
    }

    /** Records what it was asked and answers by keyword. */
    private val seen = ArrayList<MessageInput>()
    private val fakeCategorizer: (MessageInput) -> MessageCategory = { input ->
        seen += input
        when {
            "SALE" in input.body.uppercase() -> MessageCategory.Promotion
            "WIN" in input.body.uppercase() -> MessageCategory.Spam
            "DEBITED" in input.body.uppercase() -> MessageCategory.Transaction
            else -> MessageCategory.Personal
        }
    }

    private fun conversation(
        address: String,
        snippet: String,
        name: String? = null,
        threadId: Long = 1L,
        date: Long = 0L,
        others: List<String> = emptyList(),
    ) = Conversation(
        threadId = threadId,
        recipients = listOf(Recipient(address, name, null)) + others.map { Recipient(it, null, null) },
        snippet = snippet,
        dateMillis = date,
        unreadCount = 0,
    )

    private fun classify(c: Conversation) = InboxClassifier.classify(c, fakeDetector, 0.6f, fakeCategorizer)

    private fun item(c: Conversation, pinned: Boolean = false): InboxItem {
        val result = classify(c)
        return InboxItem(c, result.code, result.category, isPinned = pinned)
    }

    @Test
    fun confidentCodeIsOtpWithoutAskingTheCategorizer() {
        val result = classify(conversation("+15550100", "Your code is 482913"))
        assertEquals("482913", result.code)
        assertEquals(MessageCategory.Otp, result.category)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun lowConfidenceCodeFallsBackToCategorizer() {
        val result = classify(conversation("+15550100", "Order 482913 shipped"))
        assertNull(result.code)
        assertEquals(MessageCategory.Personal, result.category)
    }

    @Test
    fun categorizerSeesSnippetSenderAndContactFlag() {
        classify(conversation("BANK", "Hi", name = "My Bank", date = 42L))
        val input = seen.single()
        assertEquals("Hi", input.body)
        assertEquals("BANK", input.sender)
        assertTrue(input.senderIsContact)
        assertEquals(42L, input.timestampMillis)

        seen.clear()
        classify(conversation("SHOP", "Big sale"))
        assertFalse(seen.single().senderIsContact)
    }

    @Test
    fun groupsArePersonal() {
        val result = classify(conversation("+15550100", "Big sale", others = listOf("+15550101")))
        assertEquals(MessageCategory.Personal, result.category)
    }

    @Test
    fun allHidesSpamUnlessPinned() {
        val spam = item(conversation("+15550199", "You WIN a prize", threadId = 2))
        val pinnedSpam = item(conversation("+15550198", "You WIN again", threadId = 3), pinned = true)
        val friend = item(conversation("+15550101", "See you", threadId = 4))
        val items = listOf(spam, pinnedSpam, friend)
        assertEquals(listOf(pinnedSpam, friend), InboxClassifier.filter(items, InboxFilter.All))
        assertEquals(listOf(spam, pinnedSpam), InboxClassifier.filter(items, InboxFilter.Spam))
        assertEquals(listOf(friend), InboxClassifier.filter(items, InboxFilter.Personal))
    }

    @Test
    fun filtersBySection() {
        val items = listOf(
            item(conversation("+15550100", "Your code is 482913", threadId = 1)),
            item(conversation("+15550101", "See you", threadId = 2)),
            item(conversation("SHOP", "Sale", threadId = 3)),
            item(conversation("BANK", "Debited 50", threadId = 4)),
        )
        assertEquals(4, InboxClassifier.filter(items, InboxFilter.All).size)
        assertEquals(1, InboxClassifier.filter(items, InboxFilter.Personal).size)
        assertEquals(1, InboxClassifier.filter(items, InboxFilter.Codes).size)
        assertEquals(1, InboxClassifier.filter(items, InboxFilter.Promotions).size)
        assertEquals(1, InboxClassifier.filter(items, InboxFilter.Transactions).size)
        assertEquals(0, InboxClassifier.filter(items, InboxFilter.Deliveries).size)
    }

    @Test
    fun onlyChipsWithItemsAreAvailable() {
        val items = listOf(
            item(conversation("SHOP", "Sale", threadId = 1)),
            item(conversation("+15550199", "WIN", threadId = 2)),
        )
        assertEquals(
            listOf(InboxFilter.All, InboxFilter.Promotions, InboxFilter.Spam),
            InboxClassifier.available(items),
        )
        assertEquals(listOf(InboxFilter.All), InboxClassifier.available(emptyList()))
    }

    @Test
    fun emptiedChipFallsBackToAll() {
        val available = listOf(InboxFilter.All, InboxFilter.Personal)
        assertEquals(InboxFilter.Personal, InboxClassifier.effective(InboxFilter.Personal, available))
        assertEquals(InboxFilter.All, InboxClassifier.effective(InboxFilter.Spam, available))
    }

    @Test
    fun cacheReclassifiesOnlyWhenTheLatestMessageChanges() {
        val cache = ClassificationCache()
        var calls = 0
        val compute: (Conversation) -> Classification = {
            calls++
            classify(it)
        }
        val first = conversation("+15550101", "See you", threadId = 7, date = 100)
        cache.get(first, compute)
        cache.get(first.copy(unreadCount = 3), compute)
        assertEquals(1, calls)
        val newer = first.copy(snippet = "Big sale", dateMillis = 200)
        assertEquals(MessageCategory.Promotion, cache.get(newer, compute).category)
        assertEquals(2, calls)
        cache.retain(emptySet())
        assertEquals(0, cache.size)
    }

    // ------------------------------------------------------------------ spam lists

    private fun classify(c: Conversation, spam: SpamFilter) =
        InboxClassifier.classify(c, fakeDetector, 0.6f, fakeCategorizer, spam)

    @Test
    fun listedSenderIsSpamEvenWithACode() {
        val spam = SpamFilter(spamSenders = listOf(SenderPattern("+98990", isPrefix = true)))
        val result = classify(conversation("+989901234567", "Your code is 482913"), spam)
        assertEquals(MessageCategory.Spam, result.category)
        assertNull(result.code)
        assertTrue(seen.isEmpty())
    }

    @Test
    fun allowedSenderIsNotForcedToSpamByTheNumbersList() {
        val spam = SpamFilter(
            spamSenders = listOf(SenderPattern("+98990", isPrefix = true)),
            allowedSenders = listOf(SenderPattern("09901234567")),
        )
        val result = classify(conversation("+989901234567", "Your code is 482913"), spam)
        assertEquals(MessageCategory.Otp, result.category)
    }

    @Test
    fun groupsIgnoreTheNumbersList() {
        val spam = SpamFilter(spamSenders = listOf(SenderPattern("+15550100")))
        val result = classify(conversation("+15550100", "hi all", others = listOf("+15550101")), spam)
        assertEquals(MessageCategory.Personal, result.category)
    }

    @Test
    fun cacheReclassifiesEverythingWhenTheListsChange() {
        val cache = ClassificationCache()
        var calls = 0
        val c = conversation("+15550101", "See you", threadId = 7, date = 100)
        val before = SpamFilter.EMPTY
        val after = SpamFilter(spamSenders = listOf(SenderPattern("+15550101")))
        val compute = { filter: SpamFilter ->
            { conv: Conversation ->
                calls++
                classify(conv, filter)
            }
        }
        assertEquals(MessageCategory.Personal, cache.get(c, before, compute(before)).category)
        cache.get(c, before, compute(before))
        assertEquals(1, calls)
        assertEquals(MessageCategory.Spam, cache.get(c, after, compute(after)).category)
        assertEquals(2, calls)
    }
}
