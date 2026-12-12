package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RuleCategorizerTest {

    private val categorizer = RuleCategorizer()

    @Test
    fun corpusIsLargeAndCoversEveryCategory() {
        assertTrue("need >= 80 samples", CategoryCorpus.samples.size >= 80)
        for (c in MessageCategory.entries) {
            assertTrue("need >= 8 samples of $c", CategoryCorpus.samples.count { it.expected == c } >= 8)
        }
        val persian = CategoryCorpus.samples.count { TextNormalizer.isMostlyArabicScript(it.body) }
        assertTrue("need >= 25 Persian/Arabic samples, have $persian", persian >= 25)
    }

    @Test
    fun corpusIsCategorizedCorrectly() {
        val failures = CategoryCorpus.samples.mapNotNull { sample ->
            val r = categorizer.categorize(sample.input())
            if (r.category == sample.expected) {
                null
            } else {
                "want ${sample.expected} got ${r.category} (${r.confidence}) ${r.reasons} <- ${sample.body}"
            }
        }
        if (failures.isNotEmpty()) {
            fail("${failures.size}/${CategoryCorpus.samples.size} misclassified:\n" + failures.joinToString("\n"))
        }
    }

    @Test
    fun confidencesAreInRangeAndReasonsPresent() {
        for (sample in CategoryCorpus.samples) {
            val r = categorizer.categorize(sample.input())
            assertTrue(sample.body, r.confidence in 0f..1f)
            assertTrue(sample.body, r.reasons.isNotEmpty())
        }
    }

    @Test
    fun contactIsPersonalUnlessOtp() {
        val promo = MessageInput("HUGE SALE 70% off! Shop now bit.ly/xyz. Reply STOP to opt out", "+14155550100", senderIsContact = true)
        assertEquals(MessageCategory.Personal, categorizer.categorize(promo).category)
        val otp = MessageInput("Your verification code is 123456", "+14155550100", senderIsContact = true)
        assertEquals(MessageCategory.Otp, categorizer.categorize(otp).category)
    }

    private fun category(body: String, sender: String) = categorizer.categorize(MessageInput(body, sender)).category

    @Test
    fun persianPhishingIsSpam() {
        val mobile = "+989121230001"
        val bulk = "+98300012345"
        for (text in listOf(
            "بسته پستی شما در گمرک مانده است. برای آزادسازی، هزینه را پرداخت کنید: bit.ly/nmv1",
            "به دلیل آدرس ناقص، مرسوله شما برگشت خورد. برای اصلاح وارد شوید: post-nemoone.top/a",
            "مشتری گرامی، کارت شما در آستانه مسدودی است. برای فعال‌سازی وارد شوید: bit.ly/nmv2",
            "کد ملی شما مشمول دریافت بسته حمایتی شده است. ثبت‌نام: b2n.ir/nmv3",
            "ورود مشکوک به حساب شما ثبت شد. بازیابی رمز: hesab-nemoone.site/x",
        )) assertEquals(text, MessageCategory.Spam, category(text, mobile))
        // A court notice with a link is always fake, whatever the link looks like and whoever sends it.
        for (sender in listOf(mobile, bulk, "ADLIRAN")) {
            assertEquals(sender, MessageCategory.Spam, category("ابلاغیه قضایی شما صادر شد. مشاهده: https://nemoone.ir/a", sender))
            assertEquals(sender, MessageCategory.Spam, category("شکایت علیه شما ثبت شد: adliran.ir.nemoone.com/s", sender))
            assertEquals(sender, MessageCategory.Spam, category("شکایت علیه شما ثبت شد: https://adliran.ir@nemoone.com/s", sender))
        }
    }

    @Test
    fun noticesThatLookLikePhishingStay() {
        for ((text, sender) in listOf(
            "ابلاغیه جدیدی برای شما در سامانه ثنا ثبت شد. برای دیدن آن به حساب کاربری خود مراجعه کنید." to "ADLIRAN",
            "برای ثبت نام در سامانه ثنا به adliran.ir مراجعه کنید." to "ADLIRAN",
            "اینترنت شما به دلیل پایان اشتراک قطع می شود. تمدید: https://nemoone.ir/r" to "+98300012345",
            "کارت شما به دلیل سه بار رمز اشتباه مسدود شده است. به شعبه مراجعه کنید." to "NEMOONEBANK",
            "سلام، هزینه گمرک رو من پرداخت کردم" to "+989121230001",
            "فوری این رو ببین https://nemoone.ir/v" to "+989121230001",
        )) assertTrue(text, category(text, sender) != MessageCategory.Spam)
    }

    @Test
    fun aMobileNumberIsNoBank() {
        assertTrue(category("تراکنش مشکوکی در حساب شما ثبت شده. اگر شما نبودید وارد شوید.", "+989121230001") != MessageCategory.Transaction)
    }

    @Test
    fun automatedSenderWithoutSignalsIsAlert() {
        val r = categorizer.categorize(MessageInput("Thank you for choosing us.", "ACME"))
        assertEquals(MessageCategory.Alert, r.category)
        assertTrue(r.reasons.contains("sender:automated"))
    }

    @Test
    fun blankBodyIsPersonalWithLowConfidence() {
        val r = categorizer.categorize(MessageInput("   ", "+14155550100"))
        assertEquals(MessageCategory.Personal, r.category)
        assertTrue(r.confidence < 0.5f)
    }

    @Test
    fun threadUsesLatestMessagesMost() {
        val sender = "BankMellat"
        val thread = listOf(
            MessageInput("جشنواره تخفیف! لغو11", sender, timestampMillis = 1),
            MessageInput("برداشت: 500,000\nمانده: 12,000,000", sender, timestampMillis = 2),
            MessageInput("واریز: 2,000,000\nمانده: 14,000,000", sender, timestampMillis = 3),
        )
        assertEquals(MessageCategory.Transaction, categorizer.categorizeThread(thread).category)
    }

    @Test
    fun threadIgnoresOrderOfInputAndOutgoingMessages() {
        val a = "+14155550123"
        val thread = listOf(
            MessageInput("See you at 8?", a, timestampMillis = 30),
            MessageInput("sure", null, isIncoming = false, timestampMillis = 20),
            MessageInput("Flash sale 50% off! Reply STOP to opt out", a, timestampMillis = 10),
            MessageInput("ok", null, isIncoming = false, timestampMillis = 25),
        )
        val r = categorizer.categorizeThread(thread)
        assertEquals(MessageCategory.Personal, r.category)
        assertTrue(r.reasons.first().startsWith("thread:personal"))
    }

    @Test
    fun threadOfContactIsPersonal() {
        val thread = listOf(MessageInput("50% off everything, shop now", "+14155550100", senderIsContact = true))
        assertEquals(MessageCategory.Personal, categorizer.categorizeThread(thread).category)
    }

    @Test
    fun threadWithoutIncomingIsPersonal() {
        val r = categorizer.categorizeThread(listOf(MessageInput("hi", null, isIncoming = false)))
        assertEquals(MessageCategory.Personal, r.category)
    }
}
