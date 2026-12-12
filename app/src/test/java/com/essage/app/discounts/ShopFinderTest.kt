package com.essage.app.discounts

import com.essage.app.brands.ListedBrand
import com.essage.core.telephony.Brand
import org.junit.Assert.assertEquals
import org.junit.Test

/** Made-up texts. The wallet and phone company use real ids, since the list of who sends for others goes by id. */
class ShopFinderTest {
    private fun listed(id: String, en: String, fa: String) = ListedBrand(id, en, fa, emptyList(), 0, 0, null)
    private val show = { b: ListedBrand -> Brand(b.id, b.en, b.lightArgb, b.darkArgb, null) }

    private val shop = listed("sample-shop", "Sample Shop", "نمونه‌شاپ")
    private val garden = listed("garden", "Garden", "گلستان")
    private val wallet = listed("ewano", "Ewano", "اوانو")
    private val pay = listed("snapp-pay", "Snapp Pay", "اسنپ‌پی")
    private val jacket = listed("zhaket", "Zhaket", "ژاکت")
    private val finder = ShopFinder(listOf(shop, garden, wallet, pay, jacket), show)

    private fun name(body: String, from: ListedBrand? = null, sender: String = "+98700012", saved: String? = null) =
        finder.find(body, sender, saved ?: from?.en, from?.let(show)).name

    @Test fun `a shop's own text is for the shop`() {
        assertEquals("Garden", name("تخفیف نمونه شاپ با اسنپ‌پی، کد PAYAB12", from = garden))
    }

    @Test fun `a wallet sends codes for others`() {
        assertEquals("Sample Shop", name("۵۰۰ هزار تومان تخفیف نمونه‌شاپ\nبا اعتبار اوانو بخر\nکد: AB12CD", from = wallet))
        assertEquals("Sample Shop", name("با کیف پول اوانو از نمونه شاپ خرید کن. کد AB12CD", from = wallet))
        assertEquals("Snapp Pay", name("از فروشگاه‌های اسنپ‌پی خرید کن. کد AB12CD", from = wallet))
        assertEquals("Ewano", name("کد تخفیف شما AB12CD", from = wallet))
    }

    @Test fun `a shop that isn't listed is named from the text`() {
        assertEquals("نیلوفران", name("با کیف پول اوانو از نیلوفران خرید کن. کد AB12CD", from = wallet))
        // Not "Garden", which is only how its name starts.
        assertEquals("گلستان فود", name("تخفیف گلستان فود! کد AB12CD", from = wallet))
    }

    @Test fun `an unknown number is asked for its name`() {
        assertEquals("کباب نارنج", name("کباب نارنج🍽\n۱۵۰ هزار تومان هدیه\nکد: 112233445"))
        assertEquals("example.ir", name("قهوه تازه را امتحان کنید!\nکد QAHVE5\nexample.ir\nلغو11"))
        assertEquals("Garden", name("حراج بزرگGarden🔥\nکد AB12CD"))
        assertEquals("+98700012", name("تخفیف ویژه برای شما!\nکد AB12CD\nshrt.ir/x1"))
    }

    @Test fun `everyday words are not shops`() {
        assertEquals("+98700012", name("۲۰٪ تخفیف ژاکت‌های زمستانی، کد AB12CD"))
    }

    @Test fun `a saved contact keeps its name`() {
        assertEquals("Corner Cafe", name("کافه ما\nکد AB12CD", saved = "Corner Cafe"))
    }

    @Test fun `one bulk number can be many shops, and one shop many numbers`() {
        val a = finder.find("کباب نارنج\nکد 1", "+98700012", null, null)
        val b = finder.find("پیتزا بهار\nکد 1", "+98700012", null, null)
        val c = finder.find("کباب نارنج🍽\nکد 1", "+98700013", null, null)
        assertEquals(a.key, c.key)
        assertEquals(listOf("کباب نارنج", "پیتزا بهار"), listOf(a.name, b.name))
    }
}
