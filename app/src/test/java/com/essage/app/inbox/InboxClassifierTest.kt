package com.essage.app.inbox

import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.RuleCategorizer
import com.essage.core.intelligence.SpamFilter
import com.essage.core.intelligence.SpamOptions
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import com.essage.core.telephony.ThreadSample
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
    fun categorizerSeesSnippetSenderAndTime() {
        classify(conversation("SHOP", "Hi", date = 42L))
        val input = seen.single()
        assertEquals("Hi", input.body)
        assertEquals("SHOP", input.sender)
        assertFalse(input.senderIsContact)
        assertEquals(42L, input.timestampMillis)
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

    @Test
    fun cacheReclassifiesWhenTheSenderBecomesAContact() {
        val cache = ClassificationCache()
        var calls = 0
        val compute: (Conversation) -> Classification = {
            calls++
            classify(it)
        }
        val stranger = conversation("SHOP", "Big sale", threadId = 7, date = 100)
        assertEquals(MessageCategory.Promotion, cache.get(stranger, compute).category)
        val saved = stranger.copy(recipients = listOf(Recipient("SHOP", "Shop Friend", null)))
        assertEquals(MessageCategory.Personal, cache.get(saved, compute).category)
        assertEquals(2, calls)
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

    // ------------------------------------------------------------------ thread-level decision

    private fun sample(vararg incoming: String, wrote: Boolean = false) = ThreadSample(incoming.toList(), wrote)

    private fun classify(c: Conversation, recent: ThreadSample) =
        InboxClassifier.classify(c, fakeDetector, 0.6f, fakeCategorizer, recent = recent)

    @Test
    fun savedContactStaysPersonalDespiteAPromo() {
        val result = classify(conversation("+15550101", "Big sale today", name = "Sam"), sample("Big sale today", "ok", "call me"))
        assertEquals(MessageCategory.Personal, result.category)
    }

    @Test
    fun savedContactWithACodeKeepsThePillButStaysPersonal() {
        val result = classify(conversation("+15550101", "Your code is 482913", name = "Sam"))
        assertEquals("482913", result.code)
        assertEquals(MessageCategory.Personal, result.category)
    }

    @Test
    fun aThreadTheUserWroteInStaysPersonal() {
        val result = classify(
            conversation("+15550102", "Big sale today"),
            sample("Big sale today", wrote = true),
        )
        assertEquals(MessageCategory.Personal, result.category)
        val withCode = classify(conversation("+15550102", "Your code is 482913"), sample("Your code is 482913", wrote = true))
        assertEquals("482913", withCode.code)
        assertEquals(MessageCategory.Personal, withCode.category)
    }

    @Test
    fun spamRulesStillJudgeTheLatestMessageOfAThreadTheUserWroteIn() {
        val result = classify(conversation("+15550102", "You WIN a prize"), sample("You WIN a prize", wrote = true))
        assertEquals(MessageCategory.Spam, result.category)
    }

    @Test
    fun listedSenderIsSpamEvenWhenTheUserWroteInTheThread() {
        val spam = SpamFilter(spamSenders = listOf(SenderPattern("+15550102")))
        val result = InboxClassifier.classify(
            conversation("+15550102", "hello"), fakeDetector, 0.6f, fakeCategorizer, spam, sample("hello", wrote = true),
        )
        assertEquals(MessageCategory.Spam, result.category)
    }

    @Test
    fun oneNewPromoDoesNotMoveAMostlyPersonalThread() {
        val result = classify(
            conversation("+15550103", "Big sale today"),
            sample("Big sale today", "see you at 8", "ok thanks", "where are you"),
        )
        assertEquals(MessageCategory.Personal, result.category)
    }

    @Test
    fun aRunOfPromosOutvotesOneOlderPersonalText() {
        val result = classify(
            conversation("+15550103", "Sale two"),
            sample("Sale two", "Sale one", "Weekend sale", "hello"),
        )
        assertEquals(MessageCategory.Promotion, result.category)
    }

    @Test
    fun newerMessagesWeighMore() {
        // sale 5 + 3 = 8 against personal 4 + 2 = 6
        val result = classify(conversation("SHOP", "Big sale"), sample("Big sale", "hi", "Sale", "bye"))
        assertEquals(MessageCategory.Promotion, result.category)
    }

    @Test
    fun aTieGoesToTheLatestMessage() {
        // sale 5, personal 4 + 1, transaction 3 + 2: all five.
        val result = classify(
            conversation("SHOP", "Big sale"),
            sample("Big sale", "hi", "Debited 1", "Debited 2", "hello"),
        )
        assertEquals(MessageCategory.Promotion, result.category)
    }

    @Test
    fun onlyTheLatestMessageCanMakeAThreadSpam() {
        val older = classify(
            conversation("SHOP", "Sale"),
            sample("Sale", "You WIN a prize", "You WIN again", "WIN"),
        )
        assertEquals(MessageCategory.Promotion, older.category)
        val latest = classify(conversation("SHOP", "You WIN a prize"), sample("You WIN a prize", "Sale", "Sale"))
        assertEquals(MessageCategory.Spam, latest.category)
    }

    @Test
    fun aCodeInTheLatestMessageStillMakesAnUnknownSenderACodeThread() {
        val result = classify(conversation("BANK", "Your code is 482913"), sample("Your code is 482913", "Debited 50"))
        assertEquals(MessageCategory.Otp, result.category)
        assertEquals("482913", result.code)
    }

    @Test
    fun onlyFiveMessagesAreConsidered() {
        seen.clear()
        classify(conversation("SHOP", "Sale"), sample("Sale", "a", "b", "c", "d", "e", "f"))
        // The snippet plus at most four older texts.
        assertEquals(5, seen.size)
    }

    @Test
    fun withoutASampleTheLatestMessageDecides() {
        assertEquals(MessageCategory.Promotion, classify(conversation("SHOP", "Sale")).category)
    }

    @Test
    fun cachePeekAndPutFollowTheLatestMessageAndRules() {
        val cache = ClassificationCache()
        val c = conversation("+15550101", "See you", threadId = 7, date = 100)
        val rules = Any()
        assertNull(cache.peek(c, rules))
        cache.put(c, rules, Classification(null, MessageCategory.Personal))
        assertEquals(MessageCategory.Personal, cache.peek(c, rules)?.category)
        assertNull(cache.peek(c.copy(dateMillis = 200), rules))
        assertNull(cache.peek(c, Any()))
    }

    @Test
    fun aSeededResultStandsInUntilTheThreadIsClassified() {
        val cache = ClassificationCache()
        val c = conversation("BANK", "Your balance", threadId = 9, date = 100)
        val rules = Any()
        cache.seed(c, Classification(null, MessageCategory.Transaction))
        // A stand-in is never a real result for any rules...
        assertNull(cache.peek(c, rules))
        assertEquals(MessageCategory.Transaction, cache.provisional(c)?.category)
        // ...and is gone once the thread has a newer message.
        assertNull(cache.provisional(c.copy(dateMillis = 200)))
        // A real result wins, and a later seed for the same message doesn't replace it.
        cache.put(c, rules, Classification(null, MessageCategory.Alert))
        cache.seed(c, Classification(null, MessageCategory.Promotion))
        assertEquals(MessageCategory.Alert, cache.peek(c, rules)?.category)
        assertEquals(MessageCategory.Alert, cache.provisional(c)?.category)
    }

    // ------------------------------------------------------------------ spam options

    private fun withLists(c: Conversation, filter: SpamFilter, recent: ThreadSample? = null) = InboxClassifier.classify(
        conversation = c,
        detect = fakeDetector,
        threshold = 0.6f,
        categorize = { filter.categorize(it, RuleCategorizer()).category },
        spam = filter,
        recent = recent,
    )

    private val gift = "Ask about the gift card at the front desk"

    @Test
    fun aListedWordSendsTheThreadToSpamByDefault() {
        val r = withLists(conversation("+15550100", gift), SpamFilter(words = listOf("gift card")))
        assertEquals(MessageCategory.Spam, r.category)
        assertFalse(r.hidden)
    }

    @Test
    fun hideEachMessageHidesTheLatestTextAndKeepsTheThread() {
        val filter = SpamFilter(words = listOf("gift card"), options = SpamOptions(hideEachMessage = true))
        val sample = ThreadSample(incoming = listOf(gift, "Your order 1234 has shipped"), hasOutgoing = false)
        val r = withLists(conversation("+15550100", gift), filter, sample)
        assertTrue(r.hidden)
        assertTrue(r.category != MessageCategory.Spam)
    }

    @Test
    fun aThreadOfOnlyHiddenTextsIsSpam() {
        val filter = SpamFilter(words = listOf("gift card"), options = SpamOptions(hideEachMessage = true))
        val sample = ThreadSample(incoming = listOf(gift, "Another gift  card for you"), hasOutgoing = false)
        val r = withLists(conversation("+15550100", gift), filter, sample)
        assertTrue(r.hidden)
        assertEquals(MessageCategory.Spam, r.category)
        // Once the user has written there, it stays a conversation.
        val answered = withLists(conversation("+15550100", gift), filter, sample.copy(hasOutgoing = true))
        assertTrue(answered.hidden)
        assertEquals(MessageCategory.Personal, answered.category)
    }

    @Test
    fun ourOwnLatestTextIsNeverHidden() {
        val filter = SpamFilter(words = listOf("gift card"), options = SpamOptions(hideEachMessage = true))
        // The snippet is not the latest incoming text, so the user sent it.
        val sample = ThreadSample(incoming = listOf("hi"), hasOutgoing = true)
        assertFalse(withLists(conversation("+15550100", gift), filter, sample).hidden)
    }

    @Test
    fun contactsStayPersonalUnlessTheyAreChecked() {
        val scam = "Your Chase account has been suspended due to unusual activity. " +
            "Verify your account at http://chase-secure-login.com"
        val words = listOf("gift card")
        val off = SpamFilter(words = words)
        assertEquals(MessageCategory.Personal, withLists(conversation("+15550100", gift, name = "Sam"), off).category)
        assertEquals(MessageCategory.Personal, withLists(conversation("+15550100", scam, name = "Sam"), off).category)

        val on = SpamFilter(words = words, options = SpamOptions(checkContacts = true))
        assertEquals(MessageCategory.Spam, withLists(conversation("+15550100", gift, name = "Sam"), on).category)
        assertEquals(MessageCategory.Spam, withLists(conversation("+15550100", scam, name = "Sam"), on).category)
        assertEquals(MessageCategory.Personal, withLists(conversation("+15550100", "dinner at 8?", name = "Sam"), on).category)

        // Both options: the contact's text is hidden, the thread stays Personal.
        val both = SpamFilter(words = words, options = SpamOptions(hideEachMessage = true, checkContacts = true))
        val r = withLists(conversation("+15550100", gift, name = "Sam"), both)
        assertTrue(r.hidden)
        assertEquals(MessageCategory.Personal, r.category)
    }

    // ------------------------------------------------------------------ ad filter

    // Made up, in the shape of a bulk-sent Persian ad.
    private val ad = "🔥فقط امروز ۷۰٪ تخفیف روی همه کالاها🔥 حراج بزرگ پایان فصل، خرید اقساطی بدون ضامن با کد PAY70 👇 shop.ir/off لغو11"

    @Test
    fun theAdFilterHidesAStrangersAdButNotWhereTheUserWrote() {
        val off = SpamFilter()
        val all = SpamFilter(options = SpamOptions(ads = AdsFilter.All))
        val sample = ThreadSample(incoming = listOf(ad), hasOutgoing = false)
        assertFalse(withLists(conversation("+989990012345", ad), off, sample).hidden)
        val hidden = withLists(conversation("+989990012345", ad), all, sample)
        assertTrue(hidden.hidden)
        // Nothing but ads from this sender: the thread goes to Spam, like "Hide each message".
        assertEquals(MessageCategory.Spam, hidden.category)

        // A thread the user has written in is a conversation: nothing in it is hidden as an ad.
        assertFalse(withLists(conversation("+989990012345", ad), all, sample.copy(hasOutgoing = true)).hidden)
        // Nor is a saved contact's text.
        assertFalse(withLists(conversation("+989990012345", ad, name = "Sam"), all, sample).hidden)
        // Before the thread is read, whether the user wrote there is unknown: nothing is hidden yet.
        assertFalse(withLists(conversation("+989990012345", ad), all, recent = null).hidden)
    }

    @Test
    fun balancedKeepsAdsFromAServiceTheUserUses() {
        val balanced = SpamFilter(options = SpamOptions(ads = AdsFilter.Balanced))
        val all = SpamFilter(options = SpamOptions(ads = AdsFilter.All))
        val stranger = ThreadSample(incoming = listOf(ad), hasOutgoing = false)
        val service = ThreadSample(incoming = listOf(ad, "کد تایید شما 482913 است"), hasOutgoing = false)
        assertTrue(withLists(conversation("+989990012345", ad), balanced, stranger).hidden)
        assertFalse(withLists(conversation("+989990012345", ad), balanced, service).hidden)
        assertTrue(withLists(conversation("+989990012345", ad), all, service).hidden)
    }
}
