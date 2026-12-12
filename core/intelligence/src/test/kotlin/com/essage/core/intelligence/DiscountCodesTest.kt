package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Every text, shop and code here is made up. */
class DiscountCodesTest {

    /** Wednesday, 18 Azar 1405, in the evening. */
    private val sent: LocalDateTime = LocalDateTime.of(2026, 12, 9, 18, 0)

    private fun read(body: String, marketing: Float = 0.9f, at: LocalDateTime = sent) = DiscountCodes.read(body, at) { marketing }
    private fun one(body: String, marketing: Float = 0.9f, at: LocalDateTime = sent) = read(body, marketing, at).single()
    private fun codes(body: String, marketing: Float = 0.9f) = read(body, marketing).map { it.code }

    @Test fun `reads code, amount, smallest order and end`() {
        val d = one("گل‌فروشی یاس\n۵۰ هزار تومان تخفیف با کد YAS50\nحداقل خرید ۳۰۰ هزار تومان\nتا ۳۰ آذر\nلغو11")
        assertEquals(Discount("YAS50", amountRials = 500_000, minRials = 3_000_000, ends = LocalDate.of(2026, 12, 21)), d)
    }

    @Test fun `reads a percentage with its ceiling`() {
        val d = one("گلدان سفالی ۳۵٪ تخفیف دارد، سقف ۷۵،۰۰۰ تومان\nکد تخفیف: MAH-2X5\nمهلت ۱ هفته")
        assertEquals(Discount("MAH-2X5", percent = 35, capRials = 750_000, ends = LocalDate.of(2026, 12, 16)), d)
    }

    @Test fun `reads up to, rials, decimals and shorthand`() {
        one("تا ۴۰٪ تخفیف کفش با کد KAFSH4").let { assertEquals(40, it.percent); assertTrue(it.upTo) }
        assertEquals(3_450_000L, one("نان داغ با ۳,۴۵۰,۰۰۰ ریال هدیه\nکد: NAN12").amountRials)
        assertEquals(37_000_000L, one("مبل راحتی، ۳/۷ میلیون تومن تخفیف، کد تخفیف: MOBL37").amountRials)
        assertEquals(40_000_000L, one("فرش دستباف: ۴ م تخفیف، کف سفارش ۹ میلیون\nکد تخفیف FARSH4").let { assertEquals(90_000_000L, it.minRials); it.amountRials })
        assertEquals(48_000_000L, one("پالتو 4/800/000 تومان➕تا ۳۳٪\nکد تخفیف: LEBAS2").amountRials)
    }

    @Test fun `a loan or a prize is not the discount`() {
        val d = one("ماه‌پی تا ۱۲ ماه وقت می‌دهد: ۸۰ میلیون تومن از ماه‌پی اعتبار ۱۲ قسطه\nیخچال را ۳۰۰ هزار تومان ارزان‌تر ببر\nکد تخفیف: MAHPAY3\nقرعه‌کشی جایزه ۷ میلیاردی")
        assertEquals(3_000_000L, d.amountRials)
    }

    @Test fun `reads free delivery and uses`() {
        val d = one("پیک محله امروز ارسال رایگان دارد\nکد تخفیف PEYK-77 فقط ۳ بار قابل استفاده است")
        assertTrue(d.freeDelivery)
        assertEquals(3, d.uses)
    }

    @Test fun `each of several codes keeps its own line`() {
        val d = read("باغچه نیلو دو پله تخفیف دارد، کدها:\nnilo15 برای ۷۰۰ هزار تومان تخفیف، حداقل ۴ میلیون\nnilo25 برای ۳ میلیون تومان تخفیف، حداقل ۱۸ میلیون\nتا فردا")
        assertEquals(
            listOf(
                Discount("nilo15", amountRials = 7_000_000, minRials = 40_000_000, ends = LocalDate.of(2026, 12, 10)),
                Discount("nilo25", amountRials = 30_000_000, minRials = 180_000_000, ends = LocalDate.of(2026, 12, 10)),
            ),
            d,
        )
    }

    @Test fun `a code may be glued to the word before or hide marks and Persian digits`() {
        assertEquals(listOf("PAYX7MN"), codes("چتر و بارانی با ۴۵٪ تخفیف، کدPAYX7MN اسنپ پی"))
        assertEquals(listOf("PAYX7MN"), codes("۸ میلیون تخفیف دوچرخه\nPAYX7MN\nبا اسنپ‌پی"))
        assertEquals(listOf("QAHVE5"), codes("قهوه تازه\nتخفیفQAHVE5\nلغو11"))
        assertEquals(listOf("GOL25"), codes("۱۰٪ تخفیف با کُــد GOL۲۵"))
        assertEquals(listOf("TEA-10"), codes("10% off everything, use code TEA-10 at checkout"))
    }

    @Test fun `a bare number needs an amount and an end beside it`() {
        val d = one("چلوکبابی نارنج دلش برایتان تنگ شده\nکد هدیه: ۱۱۲۲۳۳۴۴۵\nبه ارزش ۲۳۰ هزار تومان، مهلت تا ۲۵ آذر")
        assertEquals("112233445", d.code)
        assertEquals(2_300_000L, d.amountRials)
        assertEquals(LocalDate.of(2026, 12, 16), d.ends)
        assertEquals(emptyList<String>(), codes("۲۰٪ تخفیف آهنگ پیشواز\nکد ۱۱۲۲۳۳۴۴"))
        assertEquals(listOf("SABZ9"), codes("۷۵ هزار تومان تخفیف تا ۲۵ آذر\nکد تخفیف 75000تومانی: SABZ9"))
    }

    @Test fun `other codes are left alone`() {
        assertEquals(emptyList<String>(), codes("کد تایید شما: AB1234", 0.1f))
        assertEquals(emptyList<String>(), codes("کد رهگیری سفارش: QX12345 با ارسال رایگان"))
        assertEquals(emptyList<String>(), codes("کد دعوت شما FRND22، با هر دوست ۱۰٪ تخفیف بگیرید"))
        assertEquals(emptyList<String>(), codes("کد دستوری *789*1# بسته ۱۰GB با تخفیف"))
        assertEquals(emptyList<String>(), codes("تخفیف ویژه با کد در سایت example.ir/OFF20"))
        assertEquals(emptyList<String>(), codes("سلام کد پروژه رو فرستادم، اسمش Main2 بود", 0.1f))
    }

    @Test fun `reads when it ends`() {
        fun ends(text: String, at: LocalDateTime = sent) = DiscountCodes.ends(TextNormalizer.normalize(text), at)
        val day = sent.toLocalDate()
        assertEquals(LocalDate.of(2026, 12, 12), ends("مهلت استفاده ۱۴۰۵/۹/۲۱ است"))
        assertEquals(LocalDate.of(2026, 12, 20), ends("valid to 2026-12-20"))
        assertEquals(day, ends("مغازه تا امشب باز است"))
        assertEquals(day.plusDays(1), ends("امروز و فردا"))
        assertEquals(day.plusDays(2), ends("۳ روز پایانی"))
        assertEquals(day.plusDays(2), ends("اعتبار: ۴۸ ساعت"))
        assertEquals(LocalDate.of(2026, 12, 11), ends("تا جمعه"))
        assertEquals(LocalDate.of(2026, 12, 12), ends("تا شنبه شب"))
        assertEquals(LocalDate.of(2026, 12, 21), ends("تا پایان پاییز"))
        assertEquals(LocalDate.of(2026, 12, 21), ends("تا آخر ماه"))
        assertEquals(LocalDate.of(2027, 3, 20), ends("تا پایان سال"))
        assertEquals(day.plusDays(1), ends("تا ۱۱ صبح"))
        assertEquals(day, ends("تا ۱۱ صبح", sent.withHour(8)))
        assertEquals(LocalDate.of(2027, 3, 25), ends("تا ۵ فروردین", LocalDateTime.of(2027, 3, 10, 9, 0)))
    }

    @Test fun `an end it can't trust is left out`() {
        fun ends(text: String) = DiscountCodes.ends(TextNormalizer.normalize(text), sent)
        assertNull(ends("فرصت محدود"))
        assertNull(ends("تا ۱۰ مهر"))
        assertNull(ends("تا ۳۱ آذر"))
        assertNull(ends("۱۴۰۴/۰۱/۰۱"))
    }

    @Test fun `the Persian calendar matches known days`() {
        assertEquals(LocalDate.of(2021, 3, 21), SolarHijri.toDate(1400, 1, 1))
        assertEquals(LocalDate.of(2025, 3, 20), SolarHijri.toDate(1403, 12, 30))
        assertEquals(LocalDate.of(2026, 3, 21), SolarHijri.toDate(1405, 1, 1))
        assertNull(SolarHijri.toDate(1404, 12, 30))
        assertEquals(SolarHijri.Day(1405, 9, 18), SolarHijri.of(LocalDate.of(2026, 12, 9)))
        var day = LocalDate.of(2010, 1, 1)
        while (day.year < 2040) {
            val h = SolarHijri.of(day)
            assertEquals(day, SolarHijri.toDate(h.year, h.month, h.day))
            day = day.plusDays(1)
        }
    }
}
