package com.essage.app.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.essage.app.bank.BankFace
import com.essage.app.bank.MoneyCard
import com.essage.app.bank.MoneyText
import com.essage.app.money.MoneyActions
import com.essage.app.money.MoneyAsk
import com.essage.app.money.MoneyListContent
import com.essage.app.money.MoneyPlace
import com.essage.app.money.MoneyReviewContent
import com.essage.app.money.MoneyScreenContent
import com.essage.app.money.MoneyState
import com.essage.app.money.MovementDetail
import com.essage.app.money.newestToLabel
import com.essage.app.otp.PopupCard
import com.essage.app.otp.PopupContent
import com.essage.app.settings.AppSettings
import com.essage.app.settings.SettingsActions
import com.essage.app.settings.SettingsPage
import com.essage.app.settings.SettingsPageContent
import com.essage.app.settings.SettingsSystem
import com.essage.app.ui.SheetSurface
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.BankMovement.Kind
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.MovementKey
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Money screens, its settings page and what cards ask. Every account, shop and amount is made up. */
class MoneyScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private val zone = ZoneId.systemDefault()
    private val now = at(24, 18)
    private val azar = MoneyMonth(1405, 9)
    private val minimum = AppSettings().moneyMinimum.rials

    /** Azar 1405 starts on 22 November 2026. */
    private fun at(day: Int, hour: Int, minute: Int = 14, monthsBack: Long = 0, zone: ZoneId = this.zone) =
        LocalDateTime.of(2026, 11, 21, hour, minute).plusDays(day.toLong()).minusDays(30 * monthsBack).atZone(zone).toInstant().toEpochMilli()

    private fun book(persian: Boolean): MoneyState {
        val records = ArrayList<MoneyBooks.Record>()
        val marks = HashMap<String, MoneyMark>()
        val left = hashMapOf(Bank.Saman to 210_000_000L, Bank.Mellat to 95_000_000L, Bank.Pasargad to 620_000_000L)
        val account = mapOf(Bank.Saman to "111-222-333301-1", Bank.Mellat to "1234561180", Bank.Pasargad to "700-55-9042")
        // In the order they happened, so each balance follows from the one before.
        val moves = ArrayList<Pair<Long, () -> Unit>>()
        fun move(bank: Bank, tomans: Long, atMillis: Long, category: String? = null, kind: Kind = Kind.Other, incoming: Boolean = false, payee: String? = null, note: String? = null) {
            moves += atMillis to {
                val rials = tomans * 10
                left[bank] = left.getValue(bank) + if (incoming) rials else -rials
                val movement = BankMovement(bank, account.getValue(bank), incoming, rials, left[bank], kind)
                records += MoneyBooks.Record(records.size + 1L, bank.ordinal + 1L, "", atMillis, movement)
                val key = MovementKey.of(movement, atMillis).toString()
                if (category != null || payee != null) marks[key] = MoneyMark(key, category, payee, null, note, atMillis)
            }
        }
        val shop = if (persian) "کتاب‌فروشی برگ" else "Barg Bookstore"
        listOf(6_400_000L, 11_200_000L, 8_300_000L, 14_100_000L, 9_700_000L).forEachIndexed { i, tomans ->
            move(Bank.Mellat, 20_000_000, at(1, 9, monthsBack = 5L - i), "salary", incoming = true)
            move(Bank.Mellat, tomans, at(12, 9, monthsBack = 5L - i), "home")
        }
        move(Bank.Saman, 38_000_000, at(1, 9), "salary", incoming = true)
        move(Bank.Saman, 9_000_000, at(2, 10), "home", Kind.Transfer)
        move(Bank.Saman, 2_600_000, at(4, 19), "groceries", Kind.Purchase)
        move(Bank.Mellat, 1_450_000, at(6, 21), "eating_out")
        move(Bank.Saman, 6_000_000, at(8, 13), "people", Kind.Transfer)
        move(Bank.Mellat, 780_000, at(9, 12), kind = Kind.Bill)
        repeat(9) { move(Bank.Mellat, 60_000L + 21_000 * it, at(10 + it, 8)) }
        move(Bank.Saman, 1_900_000, at(12, 19), "groceries", Kind.Purchase)
        move(Bank.Saman, 480_000, at(14, 17), "shopping", Kind.Purchase, payee = shop)
        move(Bank.Saman, 1_240_000, at(20, 17), kind = Kind.Purchase, payee = shop)
        move(Bank.Mellat, 860_000, at(23, 20))
        move(Bank.Saman, 540_000, at(21, 13), kind = Kind.Purchase)
        move(Bank.Saman, 4_000_000, at(22, 18), kind = Kind.Transfer)
        move(Bank.Mellat, 2_500_000, at(22, 11), incoming = true)
        repeat(24) { move(Bank.Pasargad, 3_100_000L + 170_000 * (it % 5), at(1 + it, 4, 31, zone = ZoneId.of("Asia/Tehran")), incoming = true) }
        move(Bank.Pasargad, 42_000_000, at(15, 12), "shopping", Kind.Transfer)
        moves.sortedBy { it.first }.forEach { it.second() }
        val data = MoneyData(
            marks = marks,
            business = mapOf(MovementKey.accountOf(BankMovement(Bank.Pasargad, account.getValue(Bank.Pasargad), true, 1, null)) to true),
            custom = listOf(MoneyCategory("c-1", MoneyCategory.Side.Out, name = if (persian) "باشگاه" else "Gym")),
        )
        val context = RuntimeEnvironment.getApplication()
        return MoneyState(MoneyBooks.build(records, data, zone), data, Bank.entries.associateWith { BankFace(context.getString(MoneyText.name(it))) })
    }

    private fun screen(name: String, persian: Boolean = false, business: Boolean = false, fontScale: Float = 1f) = snap(name, rtl = persian, fontScale = fontScale) {
        MoneyScreenContent(book(persian), now, MoneyPlace(azar, business), minimum)
    }

    @Test
    @Config(qualifiers = "w412dp-h1700dp-xxhdpi")
    fun money() = screen("money")

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h1700dp-xxhdpi")
    fun moneyPersian() = screen("money-fa", persian = true)

    @Test
    @Config(qualifiers = "w412dp-h1700dp-xxhdpi")
    fun business() = screen("money-business", business = true)

    @Test
    fun moneyLargeText() = screen("money-large", fontScale = 1.5f)

    @Test
    fun empty() = snap("money-empty", advanceMillis = 1_500) { MoneyScreenContent(MoneyState.EMPTY, now, MoneyPlace(azar, false), minimum) }

    @Test
    fun aMonthsRowsLeadToTheirMovements() {
        var opened: String? = null
        var asked: MoneyPlace? = null
        var place: MoneyPlace? = null
        snap("money-taps") {
            MoneyScreenContent(book(false), now, MoneyPlace(azar, false), minimum, onOpenGroup = { _, g -> opened = g }, onReview = { asked = it }, onPlace = { place = it })
        }
        compose.onNodeWithText("Review").performClick()
        assertEquals(MoneyPlace(azar, false), asked)
        compose.onNodeWithText("Business").performClick()
        assertTrue(place!!.business)
        compose.onNode(hasText("Home")).performClick()
        assertEquals("home", opened)
    }

    @Test
    fun theUnlockCardLeadsToWhereTheNewestPaymentIs() {
        assertEquals(MoneyPlace(azar, false), newestToLabel(book(false).book, minimum))
        assertEquals(null, newestToLabel(MoneyState.EMPTY.book, minimum))
    }

    @Test
    fun list() = snap("money-list") { MoneyListContent(book(false), now, MoneyPlace(azar, false), "groceries", minimum) }

    private fun review(name: String, persian: Boolean = false) = snap(name, rtl = persian) {
        MoneyReviewContent(book(persian), now, MoneyPlace(azar, false), minimum)
    }

    @Test
    fun review() = review("money-review")

    @Test
    @Config(qualifiers = PERSIAN)
    fun reviewPersian() = review("money-review-fa", persian = true)

    @Composable
    private fun Sheet(persian: Boolean) {
        val state = book(persian)
        val entry = state.book.entries.first { it.payee != null }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SheetSurface { MovementDetail(entry, state, now, note = "", onNote = {}, actions = MoneyActions(), onOpenText = {}) }
        }
    }

    @Test
    fun movement() = snap("money-movement") { Sheet(false) }

    @Test
    @Config(qualifiers = PERSIAN)
    fun movementPersian() = snap("money-movement-fa", rtl = true) { Sheet(true) }

    private fun settings(name: String, persian: Boolean = false, settings: AppSettings = AppSettings()) = snap(name, rtl = persian) {
        val business = book(persian)
        // As found, before anyone said which account is a business's.
        val state = MoneyState(
            MoneyBooks.build(business.book.entries.map { MoneyBooks.Record(it.messageId, it.threadId, "", it.atMillis, it.movement) }, business.data.copy(business = emptyMap()), zone),
            business.data,
            business.faces,
        )
        SettingsPageContent(SettingsPage.Money, settings, SettingsSystem(), SettingsActions(), onBack = {}, money = if (settings.money) state else MoneyState.EMPTY)
    }

    @Test
    @Config(qualifiers = TALL)
    fun settings() = settings("money-settings")

    @Test
    @Config(qualifiers = "fa-ldrtl-$TALL")
    fun settingsPersian() = settings("money-settings-fa", persian = true)

    @Test
    fun settingsOff() = settings("money-settings-off", settings = AppSettings(money = false))

    private fun card(incoming: Boolean = false, chosen: String? = null, persian: Boolean = false, asks: Boolean = true): MoneyCard {
        val data = MoneyData()
        val movement = BankMovement(Bank.Saman, "1", incoming, 12_400_000, null, if (incoming) Kind.Other else Kind.Purchase)
        return MoneyCard.Movement(
            setOf(2), BankFace(if (persian) "بانک سامان" else "Saman Bank"), incoming, 12_400_000,
            if (incoming) 173_600_000 else 186_000_000, if (incoming) 186_000_000 else 173_600_000, movement.kind,
            payee = if (chosen == null) null else if (persian) "کتاب‌فروشی برگ" else "Barg Bookstore",
            ask = MoneyAsk("k", MoneyBooks.suggest(movement, now, data), MoneyBooks.offered(incoming, data), data.categories.firstOrNull { it.id == chosen }).takeIf { asks },
        )
    }

    private val labels = ArrayList<String>()
    private var gone = false

    private fun popup(name: String, card: MoneyCard, rtl: Boolean = false, fontScale: Float = 1f) = snap(name, rtl = rtl, fontScale = fontScale, advanceMillis = 1_800) {
        Box(Modifier.fillMaxWidth().statusBarsPadding()) {
            PopupCard(PopupContent.Money(card), onDismissed = { gone = true }, onLabel = { _, category -> labels += category.id })
        }
    }

    private fun shot(name: String) = compose.onRoot().captureRoboImage(path(name))

    @Test
    fun oneTapFilesAPayment() {
        popup("money-card", card())
        compose.onNodeWithText("Groceries").performClick()
        compose.mainClock.advanceTimeBy(600)
        assertEquals(listOf("groceries"), labels)
        compose.onNodeWithText("Change").assertIsDisplayed()
        shot("money-card-done")
    }

    @Test
    fun moreShowsEveryCategory() {
        popup("money-card-before-more", card())
        compose.onNodeWithContentDescription("More").performClick()
        compose.mainClock.advanceTimeBy(900)
        shot("money-card-more")
        compose.onNodeWithText("Health").performClick()
        assertEquals(listOf("health"), labels)
    }

    @Test
    fun aKnownShopIsFilledIn() = popup("money-card-known", card(chosen = "shopping"))

    @Test
    fun depositCard() = popup("money-card-deposit", card(incoming = true))

    @Test
    fun missed() = popup("money-card-missed", MoneyCard.Missed(setOf(1, 2, 3), 42_000_000))

    @Test
    fun largeTextCard() = popup("money-card-large", card(), fontScale = 1.5f)

    @Test
    @Config(qualifiers = PERSIAN)
    fun cardPersian() = popup("money-card-fa", card(persian = true), rtl = true)

    @Test
    @Config(qualifiers = PERSIAN)
    fun depositCardPersian() = popup("money-card-deposit-fa", card(incoming = true, persian = true), rtl = true)

    @Test
    @Config(qualifiers = PERSIAN)
    fun missedPersian() = popup("money-card-missed-fa", MoneyCard.Missed(setOf(1, 2, 3), 42_000_000), rtl = true)

    /** With nothing to ask a card leaves after four seconds, as it always did; a question gets eight. */
    @Test
    fun onlyAQuestionStaysLonger() {
        popup("money-card-plain", card(asks = false))
        assertFalse(gone)
        android.os.SystemClock.sleep(6_000)
        compose.mainClock.advanceTimeBy(1_500)
        assertTrue(gone)
    }

    @Test
    fun aQuestionIsStillThereAfterSixSeconds() {
        popup("money-card-waits", card())
        android.os.SystemClock.sleep(6_000)
        compose.mainClock.advanceTimeBy(1_500)
        assertFalse(gone)
    }
}
