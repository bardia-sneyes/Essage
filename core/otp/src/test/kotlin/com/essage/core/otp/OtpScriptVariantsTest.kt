package com.essage.core.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Persian/Arabic script variants, the promo check and a coarse speed check for [OtpDetector]. */
class OtpScriptVariantsTest {

    private fun popup(body: String, sender: String? = null): OtpMatch? =
        OtpDetector.detect(body, sender)?.takeIf { it.confidence >= OtpDetector.POPUP_THRESHOLD }

    private fun assertCode(code: String, body: String) {
        val m = popup(body)
        assertNotNull("no code in: $body", m)
        assertEquals(code, m!!.code)
        // the span indexes the original body, whatever was folded away for matching
        assertEquals(code, OtpDetector.normalize(body.substring(m.start, m.end)))
    }

    @Test
    fun tatweelInsideKeywordIsIgnored() {
        assertCode("482913", "کـد تـأییـد شما: 482913")
    }

    @Test
    fun harakatInsideKeywordAreIgnored() {
        assertCode("482913", "رَمزِ یکبار مصرف: ۴۸۲۹۱۳")
        assertCode("482913", "كَوْد التحقق: 482913")
    }

    @Test
    fun arabicCommaAndBidiControlsAreSeparators() {
        assertCode("482913", "کد ورود،482913")
        assertCode("482913", "کد تایید:‫482913‬")
        assertCode("482913", "⁧رمز پویا⁩:‏ ۴۸۲۹۱۳")
        assertCode("482913", "کد تایید 482913، لطفا وارد کنید")
    }

    @Test
    fun persianWordsMayRunTogetherOrBeJoinedByZwnj() {
        assertCode("482913", "کدتایید شما 482913")
        assertCode("482913", "رمز یک‌بار‌مصرف: 482913")
        assertCode("482913", "رمز یکبارمصرف 482913")
        assertCode("482913", "کد‌تایید: 482913")
    }

    @Test
    fun numbersStillIndexTheOriginalBody() {
        val body = "رَمز‫ ۴۸۲۹۱۳"
        val m = OtpDetector.numbers(body).single()
        assertEquals("482913", m.code)
        assertEquals("۴۸۲۹۱۳", body.substring(m.start, m.end))
    }

    // ---------------------------------------------------------------- promo

    @Test
    fun everydayMarketingWordsAloneDoNotMakeAMessageAPromo() {
        val messages = listOf(
            "Your code is 482913. Save it somewhere safe." to "482913",
            "Use code 482913 to log in. We offer free support at any time." to "482913",
            "Your code: 4821. It is a good deal easier than a password." to "4821",
            "کد ورود شما 482913 است. این یک پیشنهاد است" to "482913",
        )
        for ((body, code) in messages) assertCode(code, body)
    }

    @Test
    fun realPromosStayBelowThePopupThreshold() {
        val promos = listOf(
            "Big sale! Use code 4821 for 20% off today",
            "Get 50% off with promo code 4821 this weekend only!",
            "Sale and discount weekend: use code 4821 at checkout",
            "Save \$15 on your order, offer ends tonight. Code 4821",
            "Sale: pay 1,500 INR only. Use code 4821",
        )
        for (body in promos) assertNull("promo read as an OTP: $body", popup(body))
    }

    @Test
    fun promoCheckNeedsPercentTwoWordsOrAPrice() {
        assertFalse(OtpDetector.looksPromotional("save the date"))
        assertFalse(OtpDetector.looksPromotional("we offer help, offer anytime"))
        assertFalse(OtpDetector.looksPromotional("pay 500 inr now"))
        assertTrue(OtpDetector.looksPromotional("20% of the total"))
        assertTrue(OtpDetector.looksPromotional("sale and discount"))
        assertTrue(OtpDetector.looksPromotional("save \$5 today"))
        assertTrue(OtpDetector.looksPromotional("تخفیف ویژه 50000 تومان"))
    }

    // ---------------------------------------------------------------- speed

    @Test
    fun detectingThousandsOfMessagesIsFast() {
        val texts = (OtpCorpus.positives.map { it.first } + OtpCorpus.negatives)
        val messages = List(5_000) { texts[it % texts.size] + " #" + it }
        repeat(2) { messages.forEach { OtpDetector.detect(it, "BANK") } } // warm up
        val start = System.nanoTime()
        messages.forEach { OtpDetector.detect(it, "BANK") }
        val millis = (System.nanoTime() - start) / 1_000_000
        // about 0.1 s on a laptop; the bound is only there to catch an accidental blow-up
        assertTrue("5000 messages took $millis ms", millis < 20_000)
    }
}
