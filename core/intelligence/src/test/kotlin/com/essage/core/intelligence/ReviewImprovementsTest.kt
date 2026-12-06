package com.essage.core.intelligence

import com.essage.core.intelligence.ExtractionType.Amount
import com.essage.core.intelligence.ExtractionType.Otp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Amount formats, script variants, sender lookups, summaries and reaction folding. */
class ReviewImprovementsTest {

    private val extractor = RuleExtractor()

    private fun amounts(body: String, sender: String? = null): List<String> =
        extractor.extract(body, sender).filter { it.type == Amount }.map { it.value }

    // ---------------------------------------------------------------- amounts

    @Test
    fun spaceGroupedThousandsAreOneAmount() {
        assertEquals(listOf("1250000 IRR"), amounts("مبلغ 1 250 000 ریال برداشت شد"))
        // a no-break space between the groups (Persian bank texts) is the same
        assertEquals(listOf("1250000 IRR"), amounts("برداشت 1 250 000 ریال"))
        assertEquals(listOf("12500 USD"), amounts("You paid 12 500 USD"))
        assertEquals(listOf("2500000 IRT"), amounts("2 500 000 تومان"))
    }

    @Test
    fun aTailOfZerosIsNeverAnAmount() {
        // without grouping support "250 000 ریال" would still read as 250000; "000" alone is junk
        assertEquals(emptyList<String>(), amounts("code 000 ریال"))
        assertEquals(emptyList<String>(), amounts("0001 USD"))
        assertEquals(listOf("0.5 USD"), amounts("0.50 USD"))
    }

    @Test
    fun smallNumbersBeforeASpacedGroupAreNotMerged() {
        // "4521" is not a one-to-three digit group, so only the spaced part is the amount
        assertEquals(listOf("250000 IRR"), amounts("ref 4521 250 000 ریال"))
    }

    @Test
    fun arabicYehRiyalIsIranianWithPersianLettersOrAnIranianSender() {
        val arabicYeh = "ريال" // ريال
        assertEquals(listOf("150 SAR"), amounts("تم خصم 150.00 $arabicYeh من بطاقتك"))
        // پ and گ exist only in Persian
        assertEquals(listOf("150 IRR"), amounts("پرداخت 150 $arabicYeh انجام شد"))
        assertEquals(listOf("150 IRR"), amounts("برداشت 150 $arabicYeh", sender = "+989121234567"))
        assertEquals(listOf("150 IRR"), amounts("برداشت 150 $arabicYeh", sender = "0098912123"))
        assertEquals(listOf("150 SAR"), amounts("برداشت 150 $arabicYeh", sender = "+966501234567"))
        // the Persian yeh was always the Iranian rial
        assertEquals(listOf("150 IRR"), amounts("تم خصم 150 ریال"))
    }

    // ---------------------------------------------------------------- script variants

    private fun matches(fragment: String, text: String) =
        TextNormalizer.keywords(fragment).containsMatchIn(TextNormalizer.normalize(text))

    @Test
    fun keywordsIgnoreTatweelAndHarakat() {
        assertTrue(matches("کد تایید", "کـد تایـیـد"))
        assertTrue(matches("کد تایید", "کَد تاییدِ"))
        assertTrue(matches("تخفیف", "تَخفیـف ویژه"))
        assertFalse(matches("تخفیف", "تخفیفات")) // still ends at a word boundary
    }

    @Test
    fun persianKeywordWordsMayBeJoinedOrSplitByZwnj() {
        assertTrue(matches("کد تایید", "کدتایید"))
        assertTrue(matches("کد تایید", "کد‌تایید"))
        assertTrue(matches("کد تایید", "کد   تایید"))
        // English fragments keep needing a gap
        assertFalse(matches("track order", "trackorder"))
        assertTrue(matches("track order", "track   order"))
    }

    @Test
    fun bidiControlsAndZeroWidthMarksNormaliseToSpaces() {
        val text = "a‫b‪c؜d⁧e"
        assertEquals("a b c d e", TextNormalizer.normalize(text))
        assertEquals(text.length, TextNormalizer.normalize(text).length)
    }

    @Test
    fun categorizerSeesPromoWordsWithMarks() {
        val result = RuleCategorizer().categorize(MessageInput("جشنواره تَخفیـف ویژه فقط تا فردا", "30001234"))
        assertEquals(MessageCategory.Promotion, result.category)
    }

    // ---------------------------------------------------------------- sender lists

    @Test
    fun senderIndexFindsTheFirstMatchInListOrder() {
        val list = listOf(
            SenderPattern("PROMO", isPrefix = true),
            SenderPattern("+98 912 123 4567"),
            SenderPattern("promo-shop"),
            SenderPattern("1400", isPrefix = true),
        )
        val index = SenderIndex(list)
        // matches both the prefix (0) and the exact id (2): the earlier entry wins
        assertSame(list[0], index.first("PROMO-SHOP"))
        assertSame(list[1], index.first("09121234567"))
        assertSame(list[3], index.first("14005"))
        assertNull(index.first("BANK"))
        assertNull(index.first(null))
        assertNull(index.first("  "))
        // exact id listed before a prefix that also matches it
        val exactFirst = listOf(SenderPattern("shop-1"), SenderPattern("shop", isPrefix = true))
        assertSame(exactFirst[0], SenderIndex(exactFirst).first("SHOP-1"))
        assertSame(exactFirst[1], SenderIndex(exactFirst).first("SHOP-2"))
    }

    @Test
    fun senderIndexAgreesWithMatches() {
        val list = listOf(
            SenderPattern("+98990", isPrefix = true),
            SenderPattern("0912", isPrefix = true),
            SenderPattern("BANK-ALERT"),
            SenderPattern("72975"),
            SenderPattern("+1 (415) 555-0123"),
            SenderPattern("garbage ?"),
        )
        val index = SenderIndex(list)
        val senders = listOf(
            "+989901234567", "09121234567", "+989121234567", "bank-alert", "BANK ALERT", "72975", "+72975",
            "4155550123", "+14155550123", "x", "garbage ?", "", "+442071234567",
        )
        for (s in senders) assertSame(s, list.firstOrNull { it.matches(s) }, index.first(s))
    }

    @Test
    fun spamFilterCopiesShareTheirLists() {
        val filter = SpamFilter(
            words = listOf("gift card"),
            spamSenders = listOf(SenderPattern("PROMO", isPrefix = true)),
            allowedSenders = listOf(SenderPattern("MYBANK")),
        )
        val copy = filter.withOptions(SpamOptions(hideEachMessage = true))
        assertEquals(filter.words, copy.words)
        for (f in listOf(filter, copy)) {
            assertEquals(SpamDecision.Spam, f.judge(MessageInput("hi", "PROMO-X")).decision)
            assertEquals(SpamDecision.NotSpam, f.judge(MessageInput("gift card", "MYBANK")).decision)
            assertEquals(SpamDecision.Spam, f.judge(MessageInput("win a gift card", "OTHER")).decision)
        }
        assertEquals(listOf("gift card"), copy.matchedWords("a GIFT  card"))
    }

    // ---------------------------------------------------------------- summary

    @Test
    fun summaryKeyFactsLeaveOutOneTimeCodes() {
        val sender = "+14155550123"
        fun m(body: String, t: Long) = MessageInput(body, sender, senderIsContact = true, timestampMillis = t)
        val thread = listOf(
            m("hey are we still on", 1),
            m("yes", 2),
            m("your verification code is 482913, don't share it", 3),
            m("Dinner at Sara's place tomorrow at 7pm, can you bring dessert?", 4),
            m("sure, I'll get a cake", 5),
            m("Also you owe me \$40 for the tickets", 6),
            m("ok sending it", 7),
        )
        val facts = ExtractiveSummarizer().summarize(thread)!!.keyFacts
        assertTrue(facts.isNotEmpty())
        assertTrue(facts.none { it.type == Otp })
    }

    // ---------------------------------------------------------------- reactions

    @Test
    fun reactionsFoldOntoTargetsWithCaseAndQuoteVariants() {
        val entries = buildList {
            add(ReactionParser.Entry("see you at 8", "a"))
            repeat(500) { add(ReactionParser.Entry("filler message number $it", "b")) }
            add(ReactionParser.Entry("Liked “see   you at 8”", "me"))
            add(ReactionParser.Entry("Loved “see you at 8”", "b"))
        }
        val resolved = ReactionParser.resolve(entries)
        assertEquals(setOf(501, 502), resolved.hidden)
        assertEquals(listOf(ReactionParser.Chip("👍", 1), ReactionParser.Chip("❤️", 1)), resolved.chips[0])
    }

    @Test
    fun previewIsStableAcrossCalls() {
        val body = "Liked “see you at 8”"
        val first = ReactionParser.preview(body)
        assertEquals("Reacted 👍 to “see you at 8”", first)
        assertEquals(first, ReactionParser.preview(body))
        assertNull(ReactionParser.preview("see you at 8"))
        assertNull(ReactionParser.preview("see you at 8"))
    }

    // ---------------------------------------------------------------- speed

    @Test
    fun categorizingThousandsOfMessagesIsFast() {
        val samples = CategoryCorpus.samples
        val categorizer = RuleCategorizer()
        val messages = List(3_000) { samples[it % samples.size].let { s -> s.copy(body = s.body + " " + it).input() } }
        messages.take(300).forEach { categorizer.categorize(it) } // warm up
        val start = System.nanoTime()
        messages.forEach { categorizer.categorize(it) }
        val millis = (System.nanoTime() - start) / 1_000_000
        // a second or two at most on a laptop; the bound only catches an accidental blow-up
        assertTrue("3000 messages took $millis ms", millis < 30_000)
    }
}
