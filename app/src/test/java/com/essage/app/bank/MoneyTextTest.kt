package com.essage.app.bank

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Amounts are written in the app's language, digits included. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class MoneyTextTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun english() {
        assertEquals("1.24M Tomans", MoneyText.tomans(context, 12_400_000))
        assertEquals("1,240,000 Tomans", MoneyText.exactTomans(context, 12_400_000))
        assertEquals("18.6M" to "17.3M", MoneyText.balances(context, 186_000_000, 173_600_000))
    }

    @Test
    @Config(qualifiers = "fa")
    fun persian() {
        assertEquals("۱٫۲۴ میلیون تومان", MoneyText.tomans(context, 12_400_000))
        assertEquals("۱٬۲۴۰٬۰۰۰ تومان", MoneyText.exactTomans(context, 12_400_000))
        assertEquals("۴۵ هزار تومان", MoneyText.tomans(context, 450_000))
        assertEquals("the word once", "۱۸٫۶" to "۱۷٫۳ میلیون", MoneyText.balances(context, 186_000_000, 173_600_000))
        assertEquals("unless they differ", "۱٫۲ میلیون" to "۸۰۰ هزار", MoneyText.balances(context, 12_000_000, 8_000_000))
    }
}
