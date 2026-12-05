package com.essage.core.intelligence

import com.essage.core.intelligence.ExtractionType.AccountNumber
import com.essage.core.intelligence.ExtractionType.Amount
import com.essage.core.intelligence.ExtractionType.DateTime
import com.essage.core.intelligence.ExtractionType.Email
import com.essage.core.intelligence.ExtractionType.Otp
import com.essage.core.intelligence.ExtractionType.PhoneNumber
import com.essage.core.intelligence.ExtractionType.TrackingNumber
import com.essage.core.intelligence.ExtractionType.Url
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractorTest {

    private val extractor = RuleExtractor()

    private fun values(body: String, type: ExtractionType): List<String> =
        extractor.extract(body).filter { it.type == type }.map { it.value }

    private fun texts(body: String, type: ExtractionType): List<String> =
        extractor.extract(body).filter { it.type == type }.map { it.text }

    // ---------------------------------------------------------------- invariants

    @Test
    fun resultsAreSortedNonOverlappingAndMatchTheBody() {
        val bodies = CategoryCorpus.samples.map { it.body } + listOf(
            "Call +1 (415) 555-0123 or email me at Ali.Rezaei@example.com before Oct 12, 2026 5:30pm",
            "UPS 1Z999AA10123456784 \$12.50 card ending 1234 https://ups.com/track?id=1",
        )
        for (body in bodies) {
            val ex = extractor.extract(body)
            for ((a, b) in ex.zipWithNext()) {
                assertTrue("sorted/non-overlapping: $ex", a.end <= b.start)
            }
            for (e in ex) assertEquals(body.substring(e.start, e.end), e.text)
        }
    }

    @Test
    fun emptyBodyHasNothing() {
        assertTrue(extractor.extract("").isEmpty())
        assertTrue(extractor.extract("   ").isEmpty())
    }

    // ---------------------------------------------------------------- OTP

    @Test
    fun otpUsesCoreOtpDetector() {
        val body = "رمز پویا: ۴۸۲۹۱۳\nمبلغ: ۱۲,۵۰۰,۰۰۰ ریال"
        val ex = extractor.extract(body)
        val otp = ex.single { it.type == Otp }
        assertEquals("482913", otp.value)
        assertEquals("۴۸۲۹۱۳", otp.text)
        assertEquals(listOf("12500000 IRR"), ex.filter { it.type == Amount }.map { it.value })
    }

    @Test
    fun noOtpInPlainNumbers() {
        assertTrue(values("I'm at room 1234, floor 5", Otp).isEmpty())
    }

    // ---------------------------------------------------------------- amounts

    @Test
    fun amountsWithSymbolsAndCodes() {
        assertEquals(listOf("45.2 USD"), values("You spent \$45.20 at STARBUCKS", Amount))
        assertEquals(listOf("12.5 EUR"), values("charged €12.50", Amount))
        assertEquals(listOf("12.5 EUR"), values("Total 12,50 € today", Amount))
        assertEquals(listOf("1234.56 GBP"), values("£1,234.56 is due", Amount))
        assertEquals(listOf("1500 INR", "23400.5 INR"), values("debited Rs 1,500.00. Avl bal Rs.23,400.50", Amount))
        assertEquals(listOf("2499 INR"), values("INR 2,499.00 spent", Amount))
        assertEquals(listOf("100 USD"), values("send me 100 dollars", Amount))
        assertEquals(listOf("2000000 USD"), values("raised \$2m this year", Amount))
    }

    @Test
    fun persianAmounts() {
        assertEquals(listOf("1500000 IRR"), values("مبلغ: ۱,۵۰۰,۰۰۰ ریال", Amount))
        assertEquals(listOf("1500000 IRR"), values("مبلغ:1500000ریال", Amount))
        assertEquals(listOf("350000 IRT"), values("پرداخت ۳۵۰٬۰۰۰ تومان", Amount))
        assertEquals(listOf("50000 IRT"), values("فقط ۵۰ هزار تومان", Amount))
        assertEquals(listOf("5000000 IRT"), values("قیمت ۵ میلیون تومن", Amount))
        assertEquals(listOf("2500000 IRR"), values("IRR 2,500,000 واریز شد", Amount))
        assertEquals(listOf("250000 IRR"), values("۲۵۰,۰۰۰ ﷼", Amount))
    }

    @Test
    fun iranianBankBareAmountsAreRialsAndKeepSign() {
        val body = "بانک ملت\nبرداشت: 500,000\nمانده: 12,000,000"
        assertEquals(listOf("500000 IRR", "12000000 IRR"), values(body, Amount))
        assertEquals(listOf("-5000000 IRR"), values("انتقال:-۵,۰۰۰,۰۰۰", Amount))
        assertEquals(listOf("-750000 IRR"), values("برداشت:750,000-", Amount))
        // tiny numbers after a keyword are counts, not money
        assertTrue(values("خرید 2 عدد", Amount).isEmpty())
    }

    @Test
    fun arabicRiyalIsNotIranianRial() {
        assertEquals(listOf("150 SAR"), values("تم خصم 150.00 ريال من بطاقتك", Amount))
        assertEquals(listOf("2300"), values("الرصيد المتاح 2,300.00", Amount))
    }

    @Test
    fun numbersWithoutCurrencyAreNotAmounts() {
        assertTrue(values("I have 3 kids and 2 dogs", Amount).isEmpty())
        assertTrue(values("Room 1234", Amount).isEmpty())
    }

    // ---------------------------------------------------------------- tracking

    @Test
    fun carrierTrackingNumbers() {
        assertEquals(listOf("1Z999AA10123456784"), values("UPS: package 1Z999AA10123456784 out for delivery", TrackingNumber))
        assertEquals(listOf("9400111202555842761234"), values("USPS 9400 1112 0255 5842 7612 34 delivered", TrackingNumber))
        assertEquals(listOf("9400111202555842761234"), values("USPS 9400111202555842761234", TrackingNumber))
        assertEquals(listOf("123456789012"), values("FedEx shipment 123456789012 arriving", TrackingNumber))
        assertEquals(listOf("1234567890"), values("DHL Express: shipment 1234567890 in transit", TrackingNumber))
        assertEquals(listOf("EA123456789US"), values("Registered mail EA123456789US sent", TrackingNumber))
        assertEquals(listOf("RR123456789IR"), values("مرسوله RR123456789IR", TrackingNumber))
    }

    @Test
    fun genericTrackingNumbers() {
        assertEquals(listOf("TBA123456789000"), values("Tracking number: TBA123456789000", TrackingNumber))
        assertEquals(listOf("AB99887766"), values("Your AWB # AB-99887766 is booked", TrackingNumber))
        assertEquals(listOf("AB-99887766"), texts("Your AWB # AB-99887766 is booked", TrackingNumber))
        assertEquals(listOf("7843920148"), values("کد رهگیری: ۷۸۴۳۹۲۰۱۴۸", TrackingNumber))
        assertEquals(listOf("123456789012345678901234"), values("مرسوله شما با کد رهگیری 123456789012345678901234 ارسال شد", TrackingNumber))
        // the word alone, without digits, is not a tracking number
        assertTrue(values("Tracking update: delivered", TrackingNumber).isEmpty())
    }

    @Test
    fun bareTwelveDigitsNeedFedexContext() {
        assertTrue(values("Your reference is 123456789012", TrackingNumber).isEmpty())
    }

    // ---------------------------------------------------------------- urls / emails

    @Test
    fun urls() {
        assertEquals(listOf("https://example.com/a?b=1"), values("Go to https://example.com/a?b=1.", Url))
        assertEquals(listOf("https://www.example.org"), values("see www.example.org, thanks", Url))
        assertEquals(listOf("https://bit.ly/3abcXyz"), values("Claim now: bit.ly/3abcXyz", Url))
        assertEquals(listOf("https://digikala.com"), values("خرید از digikala.com لغو۱۱", Url))
        assertEquals(listOf("http://192.168.10.5/apple"), values("at http://192.168.10.5/apple", Url))
        assertTrue(values("e.g. this is 1.5 times", Url).isEmpty())
    }

    @Test
    fun emails() {
        val ex = extractor.extract("Mail Ali.Rezaei@Example.com or support@shop.co.uk.")
        assertEquals(listOf("ali.rezaei@example.com", "support@shop.co.uk"), ex.filter { it.type == Email }.map { it.value })
        assertTrue("email is not also a url", ex.none { it.type == Url })
        assertEquals("Ali.Rezaei@Example.com", ex.first().text)
    }

    // ---------------------------------------------------------------- phones

    @Test
    fun phoneNumbers() {
        assertEquals(listOf("+14155550123"), values("Call +1 (415) 555-0123 now", PhoneNumber))
        assertEquals(listOf("4155550123"), values("my cell is 415-555-0123", PhoneNumber))
        assertEquals(listOf("09123456789"), values("شماره من ۰۹۱۲۳۴۵۶۷۸۹ هست", PhoneNumber))
        assertEquals(listOf("09123456789"), values("My new number is 0912 345 6789", PhoneNumber))
        assertEquals(listOf("+989121234567"), values("تماس: +98 912 123 4567", PhoneNumber))
        assertEquals(listOf("02188776655"), values("تلفن: 021-88776655", PhoneNumber))
        assertEquals(listOf("88776655"), values("تماس با شماره 88776655", PhoneNumber))
    }

    @Test
    fun notPhones() {
        assertTrue(values("1403/05/12 14:22", PhoneNumber).isEmpty())
        assertTrue(values("مبلغ 1,500,000 ریال", PhoneNumber).isEmpty())
        assertTrue(values("Your code is 482913", PhoneNumber).isEmpty())
    }

    // ---------------------------------------------------------------- dates / times

    @Test
    fun englishDateTimes() {
        assertEquals(listOf("tomorrow 17:00"), values("See you tomorrow at 5pm!", DateTime))
        assertEquals(listOf("17:00 tomorrow"), values("at 5pm tomorrow", DateTime))
        assertEquals(listOf("tomorrow 15:30"), values("Your appointment is tomorrow at 3:30 PM.", DateTime))
        assertEquals(listOf("october 10, 2026"), values("delivered on October 10, 2026.", DateTime))
        assertEquals(listOf("12 oct"), values("due 12 Oct", DateTime))
        assertEquals(listOf("2026-10-12"), values("Due 2026-10-12", DateTime))
        assertEquals(listOf("10/12/2026 09:15"), values("on 10/12/2026 9:15 am", DateTime))
        assertEquals(listOf("friday 19:30"), values("dinner friday 7:30pm?", DateTime))
        assertEquals(listOf("tonight"), values("are you free tonight", DateTime))
        assertEquals(listOf("12:00"), values("lunch at noon", DateTime).map { it.removePrefix("at ") })
        assertEquals(listOf("next monday"), values("let's do next Monday", DateTime))
    }

    @Test
    fun persianDateTimes() {
        assertEquals(listOf("فردا 17:00"), values("فردا ساعت ۵ عصر میای؟", DateTime))
        assertEquals(listOf("فردا 10:00"), values("نوبت شما فردا ساعت ۱۰ صبح است", DateTime))
        assertEquals(listOf("1403/05/12-14:22"), values("۱۴۰۳/۰۵/۱۲-۱۴:۲۲", DateTime))
        assertEquals(listOf("12 مهر"), values("جلسه ۱۲ مهر برگزار می‌شود", DateTime))
        assertEquals(listOf("امشب"), values("امشب میای؟", DateTime))
        assertEquals(listOf("پنجشنبه 20:30"), values("پنجشنبه ساعت ۲۰:۳۰ تولد علیه", DateTime))
    }

    @Test
    fun dateTimeValueNormalisation() {
        assertEquals("tomorrow 17:00", RuleExtractor.dateTimeValue("tomorrow at 5pm"))
        assertEquals("00:30", RuleExtractor.dateTimeValue("12:30 am"))
        assertEquals("12:15", RuleExtractor.dateTimeValue("12:15 p.m."))
        assertEquals("فردا 21:00", RuleExtractor.dateTimeValue("فردا ساعت 9 شب"))
    }

    @Test
    fun persianNightHours() {
        assertEquals("00:00", RuleExtractor.dateTimeValue("12 شب"))
        assertEquals("01:00", RuleExtractor.dateTimeValue("1 شب"))
        assertEquals("05:00", RuleExtractor.dateTimeValue("ساعت 5 شب"))
        assertEquals("23:00", RuleExtractor.dateTimeValue("11 شب"))
    }

    @Test
    fun ambiguousCurrencyWordsAreNotAmounts() {
        assertTrue(values("please try 3 more times", Amount).isEmpty())
        assertTrue(values("rub 5 times", Amount).isEmpty())
        assertTrue(values("bucks 5 later", Amount).isEmpty())
        assertEquals(listOf("5 USD"), values("it cost 5 bucks", Amount))
        assertEquals(listOf("100 TRY"), values("paid 100 TRY today", Amount))
    }

    @Test
    fun bareDomainWithCapitalisedTldIsNotALink() {
        assertTrue(values("call me.In an hour", Url).isEmpty())
        assertTrue(values("thanks.It was great", Url).isEmpty())
        assertEquals(listOf("https://example.com"), values("visit example.com now", Url))
        assertEquals(listOf("https://Example.com"), values("visit Example.com now", Url))
        assertEquals(listOf("https://EXAMPLE.COM"), values("visit EXAMPLE.COM now", Url))
    }

    // ---------------------------------------------------------------- accounts

    @Test
    fun accountAndCardLastFour() {
        assertEquals(listOf("1234"), values("card ending 1234 was charged", AccountNumber))
        assertEquals(listOf("5678"), values("account ending in 5678", AccountNumber))
        assertEquals(listOf("1234"), values("Your a/c XX1234 debited", AccountNumber))
        assertEquals(listOf("4402"), values("Card ****4402 used", AccountNumber))
        assertEquals(listOf("4421"), values("کارت ۶۰۳۷۹۹۷۵***۴۴۲۱ برداشت", AccountNumber))
        assertEquals(listOf("1234"), values("حساب: 1234** برداشت", AccountNumber))
        assertEquals(listOf("4455"), values("بطاقتك المنتهية 4455", AccountNumber))
        assertEquals(listOf("7001"), values("به حساب ۰۱۰۱۲۳۴۵۶۷۰۰۱ واریز شد", AccountNumber))
        assertEquals(listOf("9012"), values("acct ...9012", AccountNumber))
    }

    @Test
    fun maskedCardIsNotAPhoneOrAmount() {
        val ex = extractor.extract("Card ending 4402 charged \$12.00")
        assertEquals(listOf(AccountNumber, Amount), ex.map { it.type })
    }

    // ---------------------------------------------------------------- numbers

    @Test
    fun parseNumberHandlesSeparators() {
        assertEquals("1234.56", RuleExtractor.parseNumber("1,234.56")!!.toPlainString())
        assertEquals("1234.56", RuleExtractor.parseNumber("1.234,56")!!.toPlainString())
        assertEquals("1500000", RuleExtractor.parseNumber("1,500,000")!!.toPlainString())
        assertEquals("1500", RuleExtractor.parseNumber("1.500")!!.toPlainString())
        assertEquals("12.50", RuleExtractor.parseNumber("12,50")!!.toPlainString())
        assertEquals("1000", RuleExtractor.parseNumber("1'000")!!.toPlainString())
    }
}
