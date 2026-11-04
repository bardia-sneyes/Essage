package com.essage.core.intelligence

import com.essage.core.otp.OtpDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpamFilterTest {

    private fun words(vararg w: String) = SpamFilter(words = w.toList())

    private fun msg(body: String, sender: String? = "+15551234567", contact: Boolean = false) =
        MessageInput(body = body, sender = sender, senderIsContact = contact)

    // ------------------------------------------------------------------ words

    @Test
    fun wordsMatchWholeWordsOnly() {
        val f = words("win", "gift card")
        assertEquals(listOf("win"), f.matchedWords("You WIN today"))
        assertTrue(f.matchedWords("Open the window").isEmpty())
        assertTrue(f.matchedWords("winner winner").isEmpty())
        assertTrue(f.matchedWords("twin peaks").isEmpty())
        assertEquals(listOf("win"), f.matchedWords("win!"))
        assertEquals(listOf("win"), f.matchedWords("(win)"))
    }

    @Test
    fun phrasesMatchWithAnyAmountOfWhitespaceButNotInsideWords() {
        val f = words("gift card")
        assertEquals(listOf("gift card"), f.matchedWords("A free Gift   Card for you"))
        assertEquals(listOf("gift card"), f.matchedWords("gift\ncard"))
        assertEquals(listOf("gift card"), f.matchedWords("gift\t \r\n card"))
        assertEquals(listOf("gift card"), f.matchedWords("giftcard"))
        assertTrue(f.matchedWords("gift cards").isEmpty())
        assertTrue(f.matchedWords("regift card").isEmpty())
    }

    @Test
    fun unicodeSpacesCountAsWhitespace() {
        val f = words("gift card")
        for (space in listOf("\u00A0", "\u2002", "\u2003", "\u2009", "\u3000", "\u200B", "\u2028", "\uFEFF", "\u205F")) {
            assertEquals(space.codePointAt(0).toString(16), listOf("gift card"), f.matchedWords("a gift${space}card"))
        }
    }

    @Test
    fun listedPhrasesAreTrimmedAndSpacingInsideThemDoesNotMatter() {
        for (entry in listOf("  gift card  ", "\tgift\u00A0\u00A0card\n", "gift      card", "\u2003gift card\u200B")) {
            val f = words(entry)
            assertEquals(entry, 1, f.matchedWords("Claim your GIFT CARD now").size)
            assertEquals(entry, 1, f.matchedWords("Claim your gift  \n card now").size)
            assertEquals(entry, 1, f.matchedWords("Claim your giftcard now").size)
        }
        // A single word with spaces around it is still a whole word.
        assertEquals(1, words("  win ").matchedWords("you win!").size)
        assertTrue(words("  win ").matchedWords("winner").isEmpty())
        assertEquals("gift card", SpamFilter.tidyPhrase("\u2003 gift \t card\u200B "))
    }

    @Test
    fun matchingIgnoresCase() {
        assertEquals(listOf("Lucky Draw"), words("Lucky Draw").matchedWords("LUCKY DRAW tonight"))
    }

    @Test
    fun specialCharactersInWordsAreLiteral() {
        val f = words("bit.ly", "a+b")
        assertEquals(listOf("bit.ly"), f.matchedWords("go to bit.ly/x"))
        assertTrue(f.matchedWords("bitxly").isEmpty())
        assertEquals(listOf("a+b"), f.matchedWords("try a+b now"))
    }

    @Test
    fun persianWholeWords() {
        val f = words("برنده شدید", "وام فوری")
        assertEquals(listOf("برنده شدید"), f.matchedWords("تبریک! شما برنده شدید."))
        // A longer word that only starts with it does not count.
        assertTrue(words("وام").matchedWords("وامدار عزیز").isEmpty())
        assertEquals(listOf("وام"), words("وام").matchedWords("وام شما تایید شد"))
        assertEquals(listOf("وام فوری"), f.matchedWords("وام  فوری بدون ضامن"))
    }

    @Test
    fun persianLetterVariantsZwnjAndDiacriticsAreNormalised() {
        // Arabic yeh and kaf in the message, Persian in the list (and the other way round).
        assertEquals(1, words("کارت هدیه").matchedWords("كارت هديه رايگان").size)
        assertEquals(1, words("كارت هديه").matchedWords("کارت هدیه رایگان").size)
        // ZWNJ, a space or nothing between Persian words all match.
        val f = words("می شود")
        assertEquals(1, f.matchedWords("حساب شما مسدود می‌شود").size)
        assertEquals(1, f.matchedWords("حساب شما مسدود میشود").size)
        assertEquals(1, f.matchedWords("حساب شما مسدود می شود").size)
        // Hamza above and tatweel are ignored.
        assertEquals(1, words("جایزه").matchedWords("جایزهٔ ویژه").size)
        assertEquals(1, words("جایزه").matchedWords("جایـــزه ویژه").size)
    }

    @Test
    fun persianDigitsMatchAsciiDigits() {
        assertEquals(1, words("50 میلیون").matchedWords("جایزه ۵۰ میلیون تومانی").size)
    }

    @Test
    fun blankAndDuplicateWordsAreIgnored() {
        val f = SpamFilter(words = listOf("  ", "Gift Card", "gift   card", ""))
        assertEquals(listOf("Gift Card"), f.words)
    }


    // ------------------------------------------------------------------ senders

    @Test
    fun exactNumbersMatchAcrossFormats() {
        val p = SenderPattern("+98 912 123 4567")
        assertTrue(p.matches("+989121234567"))
        assertTrue(p.matches("09121234567"))
        assertTrue(p.matches("00989121234567"))
        assertTrue(p.matches("۰۹۱۲۱۲۳۴۵۶۷"))
        assertFalse(p.matches("+989121234568"))
        assertFalse(p.matches("+19121234567")) // same digits, other country
        assertTrue(SenderPattern("(555) 010-0199").matches("+1 555 010 0199"))
    }

    @Test
    fun shortCodesMatchExactly() {
        val p = SenderPattern("3000123")
        assertTrue(p.matches("3000123"))
        assertTrue(p.matches("+983000123"))
        assertFalse(p.matches("30001234"))
    }

    @Test
    fun internationalPrefix() {
        val p = SenderPattern("+98990", isPrefix = true)
        assertTrue(p.matches("+989901234567"))
        assertTrue(p.matches("00989901234567"))
        assertTrue(p.matches("09901234567")) // national format, assumed domestic
        assertFalse(p.matches("+989121234567"))
        assertFalse(p.matches("09121234567"))
        assertFalse(p.matches("+19901234567"))
    }

    @Test
    fun nationalAndBarePrefixes() {
        val national = SenderPattern("0990", isPrefix = true)
        assertTrue(national.matches("09901234567"))
        assertTrue(national.matches("+989901234567"))
        assertFalse(national.matches("09121234567"))

        val bare = SenderPattern("1400", isPrefix = true)
        assertTrue(bare.matches("14001234"))
        assertTrue(bare.matches("+9814001234"))
        assertFalse(bare.matches("30001400"))
    }

    @Test
    fun countryCodeOnlyPrefixDoesNotSwallowNationalNumbers() {
        val p = SenderPattern("+98", isPrefix = true)
        assertTrue(p.matches("+989121234567"))
        assertFalse(p.matches("09121234567"))
    }

    @Test
    fun alphanumericSenderIds() {
        val exact = SenderPattern("Promo-Shop")
        assertTrue(exact.matches("PROMO-SHOP"))
        assertTrue(exact.matches("promo-shop "))
        assertFalse(exact.matches("PROMO-SHOP2"))
        assertFalse(exact.matches("+15551234567"))

        val prefix = SenderPattern("AD-", isPrefix = true)
        assertTrue(prefix.matches("AD-LOANS"))
        assertFalse(prefix.matches("VM-HDFCBK"))
    }

    @Test
    fun parseReadsStarAsPrefixAndRejectsBlank() {
        assertEquals(SenderPattern("+98990", isPrefix = true), SenderPattern.parse(" +98990* "))
        assertEquals(SenderPattern("1400", isPrefix = true), SenderPattern.parse("۱۴۰۰", prefix = true))
        assertEquals(SenderPattern("BANK"), SenderPattern.parse("BANK"))
        assertNull(SenderPattern.parse("   "))
        assertNull(SenderPattern.parse("*"))
    }

    @Test
    fun keysIdentifyTheSameEntry() {
        assertEquals(SenderPattern("+989121234567").key, SenderPattern("09121234567").key)
        assertEquals(SenderPattern("BANK").key, SenderPattern("bank").key)
        assertNotEquals(SenderPattern("1400").key, SenderPattern("1400", isPrefix = true).key)
    }

    // ------------------------------------------------------------------ decision

    @Test
    fun listedSenderIsSpam() {
        val f = SpamFilter(spamSenders = listOf(SenderPattern("+98990", isPrefix = true)))
        val v = f.judge(msg("hello", "+989901112233"))
        assertTrue(v.isSpam)
        assertEquals(listOf("number-list:+98990*"), v.reasons)
        assertEquals(SpamDecision.Rules, f.judge(msg("hello", "+989121112233")).decision)
    }

    @Test
    fun listedSenderBeatsContactAndOtp() {
        val f = SpamFilter(spamSenders = listOf(SenderPattern("+15551234567")))
        assertTrue(f.judge(msg("hi it's me", contact = true)).isSpam)
        assertTrue(f.judge(msg("Your verification code is 482913")).isSpam)
    }

    @Test
    fun wordMatchIsSpamWithReasons() {
        val v = words("you have won").judge(msg("Congrats, YOU HAVE WON a car"))
        assertTrue(v.isSpam)
        assertEquals(listOf("word-list:you have won"), v.reasons)
    }

    @Test
    fun contactsAreExemptFromWords() {
        val v = words("work from home").judge(msg("I'll work from home tomorrow", contact = true))
        assertEquals(SpamDecision.Rules, v.decision)
        assertEquals(listOf("exempt:contact"), v.reasons)
    }

    @Test
    fun oneTimeCodesAreExemptFromWords() {
        val body = "Your verification code is 482913. Do not share it."
        val otp = OtpDetector.detect(body, "+15551234567")
        assertTrue(otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD)
        val v = words("verification code").judge(msg(body))
        assertEquals(SpamDecision.Rules, v.decision)
        assertEquals(listOf("exempt:otp"), v.reasons)
    }

    @Test
    fun allowListBeatsNumbersListAndWords() {
        val f = SpamFilter(
            words = listOf("you have won"),
            spamSenders = listOf(SenderPattern("+1555", isPrefix = true)),
            allowedSenders = listOf(SenderPattern("+15551234567")),
        )
        val v = f.judge(msg("You have won!"))
        assertEquals(SpamDecision.NotSpam, v.decision)
        assertEquals(listOf("allow-list:+15551234567"), v.reasons)
        assertTrue(f.judge(msg("You have won!", "+15559999999")).isSpam)
    }

    @Test
    fun outgoingMessagesAreLeftToTheRules() {
        val f = SpamFilter(words = listOf("you have won"), spamSenders = listOf(SenderPattern("+15551234567")))
        assertEquals(SpamDecision.Rules, f.judge(msg("you have won").copy(isIncoming = false)).decision)
    }

    // ------------------------------------------------------------------ with the rules

    private val scam = "Your Chase account has been suspended due to unusual activity. " +
        "Verify your account at http://chase-secure-login.com"

    @Test
    fun scoringRulesStillApplyWithEmptyLists() {
        val r = SpamFilter.EMPTY.categorize(msg(scam), RuleCategorizer())
        assertEquals(MessageCategory.Spam, r.category)
    }

    @Test
    fun allowListOverridesTheScoringRules() {
        val f = SpamFilter(allowedSenders = listOf(SenderPattern("+15551234567")))
        val r = f.categorize(msg(scam), RuleCategorizer())
        assertNotEquals(MessageCategory.Spam, r.category)
        assertTrue(r.reasons.contains("allow-list:+15551234567"))
    }

    @Test
    fun allowListNeverReturnsSpamEvenFromOtherRules() {
        val alwaysSpam = object : Categorizer {
            override fun categorize(input: MessageInput) = CategoryResult(MessageCategory.Spam, 0.9f, listOf("model"))
        }
        val f = SpamFilter(allowedSenders = listOf(SenderPattern("+15551234567")))
        assertEquals(MessageCategory.Personal, f.categorize(msg("hi"), alwaysSpam).category)
    }

    @Test
    fun spamRulesFlagTurnsOffOnlyTheScamScoring() {
        val rules = RuleCategorizer()
        assertNotEquals(MessageCategory.Spam, rules.categorize(msg(scam).copy(spamRules = false)).category)
        val otp = rules.categorize(msg("Your verification code is 482913").copy(spamRules = false))
        assertEquals(MessageCategory.Otp, otp.category)
    }

    @Test
    fun wordsCatchWhatTheRulesMiss() {
        val body = "Easy job: work from home and get paid weekly"
        assertNotEquals(MessageCategory.Spam, RuleCategorizer().categorize(msg(body)).category)
        val r = words("work from home").categorize(msg(body), RuleCategorizer())
        assertEquals(MessageCategory.Spam, r.category)
        assertEquals(listOf("word-list:work from home"), r.reasons)
    }

    @Test
    fun realCodesStayCodesWhateverTheWords() {
        val f = words("verify your account", "verification code")
        val r = f.categorize(msg("Your verification code is 482913. Verify your account with it."), RuleCategorizer())
        assertEquals(MessageCategory.Otp, r.category)
    }

    // ------------------------------------------------------------------ options

    private val hideEach = SpamOptions(hideEachMessage = true)

    @Test
    fun hideEachMessageHidesWordMatchesInsteadOfMakingThemSpam() {
        val f = SpamFilter(words = listOf("work from home"), options = hideEach)
        val body = "Easy job: work from home and get paid weekly"
        assertTrue(f.hides(msg(body)))
        val r = f.categorize(msg(body), RuleCategorizer())
        assertNotEquals(MessageCategory.Spam, r.category)
        assertTrue(r.reasons.contains("hidden:word-list:work from home"))
        // Without the option nothing is hidden: the message is spam.
        assertFalse(words("work from home").hides(msg(body)))
    }

    @Test
    fun hideEachMessageLeavesOtherMessagesAlone() {
        val f = SpamFilter(
            words = listOf("work from home"),
            spamSenders = listOf(SenderPattern("+15550000000")),
            allowedSenders = listOf(SenderPattern("+15559999999")),
            options = hideEach,
        )
        assertFalse(f.hides(msg("see you at home")))
        assertFalse(f.hides(msg("work from home").copy(isIncoming = false)))
        assertFalse(f.hides(msg("work from home", "+15559999999")))
        // A listed sender's thread is spam as a whole; its texts are not hidden one by one.
        assertFalse(f.hides(msg("work from home", "+15550000000")))
        assertTrue(f.judge(msg("work from home", "+15550000000")).isSpam)
        assertFalse(f.hides(msg("Your verification code is 482913. Work from home.")))
    }

    @Test
    fun contactsAreHiddenOnlyWhenTheyAreChecked() {
        val body = "I'll work from home tomorrow"
        assertFalse(SpamFilter(words = listOf("work from home"), options = hideEach).hides(msg(body, contact = true)))
        val checked = SpamFilter(words = listOf("work from home"), options = hideEach.copy(checkContacts = true))
        assertTrue(checked.hides(msg(body, contact = true)))
    }

    @Test
    fun checkContactsAppliesWordsAndScoringToContacts() {
        val off = words("work from home")
        assertNotEquals(MessageCategory.Spam, off.categorize(msg("I'll work from home tomorrow", contact = true), RuleCategorizer()).category)
        assertNotEquals(MessageCategory.Spam, off.categorize(msg(scam, contact = true), RuleCategorizer()).category)

        val on = SpamFilter(words = listOf("work from home"), options = SpamOptions(checkContacts = true))
        assertTrue(on.judge(msg("I'll work from home tomorrow", contact = true)).isSpam)
        assertEquals(MessageCategory.Spam, on.categorize(msg(scam, contact = true), RuleCategorizer()).category)
        // An ordinary text from a contact stays personal.
        assertEquals(MessageCategory.Personal, on.categorize(msg("dinner at 8?", contact = true), RuleCategorizer()).category)
        // Codes are still codes.
        assertEquals(MessageCategory.Otp, on.categorize(msg("Your verification code is 482913", contact = true), RuleCategorizer()).category)
    }

    @Test
    fun withOptionsKeepsTheLists() {
        val f = words("gift card")
        assertTrue(f.withOptions(SpamOptions()) === f)
        val g = f.withOptions(hideEach)
        assertEquals(f.words, g.words)
        assertEquals(hideEach, g.options)
    }

    @Test
    fun wrapperReadsTheLatestFilterOnEveryCall() {
        var current = SpamFilter.EMPTY
        val c = SpamAwareCategorizer(RuleCategorizer()) { current }
        assertNotEquals(MessageCategory.Spam, c.categorize(msg("see you at home")).category)
        current = SpamFilter(spamSenders = listOf(SenderPattern("+15551234567")))
        assertEquals(MessageCategory.Spam, c.categorize(msg("see you at home")).category)
        assertTrue(c.withoutSpamLists() is RuleCategorizer)
    }
}
