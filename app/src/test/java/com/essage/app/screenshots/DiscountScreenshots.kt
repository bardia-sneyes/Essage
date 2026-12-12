package com.essage.app.screenshots

import com.essage.app.discounts.DiscountOffer
import com.essage.app.discounts.DiscountsContent
import com.essage.app.discounts.Shop
import com.essage.app.discounts.ShopDiscounts
import com.essage.core.intelligence.Discount
import com.essage.core.telephony.Brand
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test
import org.robolectric.annotation.Config

/** The Discounts screen, with made-up shops and codes. */
class DiscountScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private val today: LocalDate = Instant.ofEpochMilli(Fakes.now).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun offer(shop: Shop, discount: Discount, sentBy: String? = null, daysAgo: Int = 2) = DiscountOffer(
        discount = discount, shop = shop, sentBy = sentBy, sentMillis = Fakes.now - daysAgo * Fakes.DAY, threadId = 1,
        address = "700012", messageKey = "sms-1", sender = shop.name, senderBrand = shop.brand,
    )

    private fun shops(persian: Boolean): List<ShopDiscounts> {
        fun shop(id: String, en: String, fa: String, argb: Long?) = (if (persian) fa else en).let { name ->
            Shop(id, name, argb?.let { Brand(id, name, it.toInt(), it.toInt(), null) })
        }
        val grill = shop("grill", "کباب نارنج", "کباب نارنج", null)
        val market = shop("sample-market", "Sample Market", "بازار نمونه", 0xFF00695C)
        val store = shop("sample-shop", "Sample Shop", "فروشگاه نمونه", 0xFFC62828)
        val site = shop("site", "example.ir", "example.ir", null)
        val wallet = if (persian) "کیف نمونه" else "Sample Wallet"
        return listOf(
            ShopDiscounts(grill, listOf(offer(grill, Discount("112233445", amountRials = 1_500_000, ends = today)))),
            ShopDiscounts(
                market,
                listOf(
                    offer(market, Discount("7N2KQ8", amountRials = 2_000_000, uses = 2, ends = today.plusDays(1))),
                    offer(market, Discount("SMP-9XKQ2LMTRA", minRials = 5_000_000, freeDelivery = true), daysAgo = 5),
                ),
            ),
            ShopDiscounts(
                store,
                listOf(
                    offer(store, Discount("NILO25", amountRials = 20_000_000, minRials = 100_000_000, ends = today.plusDays(9)), sentBy = wallet),
                    offer(store, Discount("SHOP70", percent = 70, upTo = true), daysAgo = 0),
                ),
            ),
            ShopDiscounts(site, listOf(offer(site, Discount("QAHVE5", percent = 25, capRials = 600_000, ends = today.plusDays(20))))),
        )
    }

    private fun screen(name: String, shops: List<ShopDiscounts>?, rtl: Boolean = false, fontScale: Float = 1f) = snap(name, rtl = rtl, fontScale = fontScale) {
        DiscountsContent(shops = shops, now = Fakes.now, onBack = {}, onOpen = {}, onCopy = {}, onUsed = {})
    }

    @Test
    fun list() = screen("discounts", shops(false))

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun listPersian() = screen("discounts-fa", shops(true), rtl = true)

    @Test
    fun listLargeText() = screen("discounts-large", shops(false), fontScale = 1.6f)

    @Test
    fun empty() = screen("discounts-empty", emptyList())

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun emptyPersian() = screen("discounts-empty-fa", emptyList(), rtl = true)
}
