package com.essage.app.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.essage.app.bank.BankFace
import com.essage.app.bank.MoneyCard
import com.essage.app.bank.MoneyText
import com.essage.app.home.HomeScreen
import com.essage.app.home.HomeTab
import com.essage.app.inbox.InboxContent
import com.essage.app.inbox.ThreadSelection
import com.essage.app.money.ContactRuleSheet
import com.essage.app.money.MoneyActions
import com.essage.app.money.MoneyAsk
import com.essage.app.money.MoneyContact
import com.essage.app.money.MoneyContactCard
import com.essage.app.money.MoneyEdit
import com.essage.app.money.MoneyEditor
import com.essage.app.money.MoneyListContent
import com.essage.app.money.MoneyOfContact
import com.essage.app.money.MoneyPlace
import com.essage.app.money.MoneyReviewContent
import com.essage.app.money.MoneyScreenContent
import com.essage.app.money.MoneySpan
import com.essage.app.money.MoneyState
import com.essage.app.money.MoneyView
import com.essage.app.money.newestToLabel
import com.essage.app.otp.PopupCard
import com.essage.app.otp.PopupContent
import com.essage.app.settings.AccountSheet
import com.essage.app.settings.AppSettings
import com.essage.app.settings.CategorySheet
import com.essage.app.settings.MoneyPage
import com.essage.app.settings.MoneyPageContent
import com.essage.app.settings.MonthStartDialog
import com.essage.app.settings.SettingsActions
import com.essage.app.settings.SettingsPage
import com.essage.app.settings.SettingsPageContent
import com.essage.app.settings.SettingsSystem
import com.essage.app.ui.SheetSurface
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.BankMovement.Kind
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.MoneyRule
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

/** The Financials screens, their settings and what cards ask. Every account, shop and amount is made up. */
class MoneyScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private val zone = ZoneId.systemDefault()
    private val now = at(24, 18)
    private val azar = MoneyMonth(1405, 9)
    private val options = AppSettings().moneyOptions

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
            looks = mapOf("groceries" to MoneyLook("groceries", limitRials = 60_000_000), "eating_out" to MoneyLook("eating_out", limitRials = 10_000_000)),
            rules = listOf(
                MoneyRule(MoneyRule.Kind.Payee, MoneyRule.shopKey(shop), contact = "barg"),
                MoneyRule(MoneyRule.Kind.Contact, "sara", MoneyRule.ASK, title = "Sara"),
                MoneyRule(MoneyRule.Kind.Amount, MoneyRule.amountKey("Saman|" + account.getValue(Bank.Saman), false, 90_000_000), "home"),
            ),
            custom = listOf(MoneyCategory("c-1", MoneyCategory.Side.Out, name = if (persian) "باشگاه" else "Gym")),
        )
        val context = RuntimeEnvironment.getApplication()
        val contacts = listOf(MoneyContact("barg", shop, 50), MoneyContact("sara", if (persian) "سارا" else "Sara", 51))
        return MoneyState(MoneyBooks.build(records, data, zone, options), data, Bank.entries.associateWith { BankFace(context.getString(MoneyText.name(it))) }, contacts)
    }

    private fun view(business: Boolean = false, span: MoneySpan = MoneySpan.Month, only: String? = null) = MoneyView(azar, business, span, only)

    private fun screen(name: String, persian: Boolean = false, fontScale: Float = 1f, view: MoneyView = view()) = snap(name, rtl = persian, fontScale = fontScale) {
        MoneyScreenContent(book(persian), now, view)
    }

    @Test
    @Config(qualifiers = "w412dp-h1900dp-xxhdpi")
    fun money() = screen("money")

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h1900dp-xxhdpi")
    fun moneyPersian() = screen("money-fa", persian = true)

    @Test
    @Config(qualifiers = "w412dp-h1700dp-xxhdpi")
    fun business() = screen("money-business", view = view(business = true))

    @Test
    fun moneyLargeText() = screen("money-large", fontScale = 1.5f)

    @Test
    @Config(qualifiers = "w412dp-h1500dp-xxhdpi")
    fun months() = screen("money-months", view = view(span = MoneySpan.HalfYear))

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h1500dp-xxhdpi")
    fun monthsPersian() = screen("money-months-fa", persian = true, view = view(span = MoneySpan.HalfYear))

    @Test
    fun empty() = snap("money-empty", advanceMillis = 1_500) { MoneyScreenContent(MoneyState.EMPTY, now, view()) }

    @Test
    fun aMonthsRowsLeadToTheirMovements() {
        var opened: String? = null
        var asked: MoneyPlace? = null
        var next: MoneyView? = null
        snap("money-taps") {
            MoneyScreenContent(book(false), now, view(), onOpenGroup = { _, g -> opened = g }, onReview = { asked = it }, onView = { next = it })
        }
        compose.onNodeWithText("Business").performClick()
        assertTrue(next!!.business)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Review"))
        compose.onNodeWithText("Review").performClick()
        assertEquals(MoneyPlace(azar, false), asked)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Home"))
        compose.onNode(hasText("Home")).performClick()
        assertEquals("home", opened)
    }

    @Test
    fun theUnlockCardLeadsToWhereTheNewestPaymentIs() {
        assertEquals(MoneyPlace(azar, false), newestToLabel(book(false).book))
        assertEquals(null, newestToLabel(MoneyState.EMPTY.book))
    }

    @Test
    fun list() = snap("money-list") { MoneyListContent(book(false), now, MoneyPlace(azar, false), "groceries") }

    private fun review(name: String, persian: Boolean = false, onFile: (List<MoneyEntry>, MoneyCategory) -> Unit = { _, _ -> }) = snap(name, rtl = persian) {
        MoneyReviewContent(book(persian), now, MoneyPlace(azar, false), onFile = onFile)
    }

    @Test
    fun severalPaymentsAreFiledTogether() {
        var filed: Pair<Int, String>? = null
        review("money-review") { entries, category -> filed = entries.size to category.id }
        compose.onNodeWithText("Transfer").performClick()
        compose.onNodeWithText("Card purchase").performClick()
        compose.waitForIdle()
        shot("money-review-picked")
        compose.onNodeWithText("To a person").performClick()
        assertEquals(2 to "people", filed)
    }

    @Test
    @Config(qualifiers = PERSIAN)
    fun reviewPersian() = review("money-review-fa", persian = true)

    @Composable
    private fun Sheet(persian: Boolean, shop: Boolean = true, start: MoneyEdit? = null) {
        val state = book(persian)
        val entry = state.book.entries.first { if (shop) it.payee != null else !it.incoming && it.rials == 40_000_000L }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SheetSurface { MoneyEditor(entry, state, now, MoneyActions(), onDismiss = {}, start = start) }
        }
    }

    private val split = MoneyEdit(category = "groceries", split = listOf(MoneyEdit.Share("groceries"), MoneyEdit.Share("health", "400000")))

    @Test
    fun editor() = snap("money-editor") { Sheet(false) }

    @Test
    @Config(qualifiers = PERSIAN)
    fun editorPersian() = snap("money-editor-fa", rtl = true) { Sheet(true) }

    @Test
    @Config(qualifiers = TALL)
    fun editorSplit() = snap("money-editor-split") { Sheet(false, shop = false, start = split) }

    @Test
    @Config(qualifiers = "fa-ldrtl-$TALL")
    fun editorSplitPersian() = snap("money-editor-split-fa", rtl = true) { Sheet(true, shop = false, start = split) }

    @Test
    fun editorLargeText() = snap("money-editor-large", fontScale = 1.5f) { Sheet(false) }

    private fun contact(name: String, persian: Boolean = false) = snap(name, rtl = persian) {
        val state = book(persian)
        Column(Modifier.padding(16.dp)) { MoneyContactCard(MoneyOfContact("barg", "Barg", state)) {} }
    }

    @Test
    fun contact() = contact("money-contact")

    @Test
    @Config(qualifiers = PERSIAN)
    fun contactPersian() = contact("money-contact-fa", persian = true)

    @Test
    fun contactRule() = snap("money-contact-rule") {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SheetSurface { ContactRuleSheet(MoneyOfContact("sara", "Sara", book(false))) {} }
        }
    }

    private fun home(name: String, persian: Boolean = false, tab: HomeTab = HomeTab.Financials, financials: Boolean = true) = snap(name, rtl = persian) {
        HomeScreen(
            tab, onTab = { tabs += it }, financials = financials, toLabel = 5,
            messages = { docked, _ -> docks += docked },
            money = { MoneyScreenContent(book(persian), now, view()) },
        )
    }

    private val tabs = ArrayList<HomeTab>()
    private val docks = ArrayList<Boolean>()

    @Test
    fun home() {
        home("money-home")
        compose.onNodeWithText("Messages").performClick()
        assertEquals(listOf(HomeTab.Messages), tabs)
    }

    @Test
    @Config(qualifiers = PERSIAN)
    fun homePersian() = home("money-home-fa", persian = true)

    @Test
    fun homeOnMessages() = home("money-home-messages", tab = HomeTab.Messages)

    /** The inbox itself under the dock; [atEnd] scrolls to its last row, which must stay clear of it. */
    private fun inbox(name: String, persian: Boolean = false, fontScale: Float = 1f, textScale: Float = 1f, atEnd: Boolean = false, selecting: Boolean = false) {
        val state = if (persian) Fakes.inboxPersian else Fakes.inboxPopulated
        snap(name, rtl = persian, fontScale = fontScale, textScale = textScale) {
            HomeScreen(
                HomeTab.Messages, onTab = {}, financials = true, toLabel = 5,
                messages = { docked, onSelecting ->
                    if (selecting) LaunchedEffect(Unit) { onSelecting(true) }
                    InboxContent(
                        state = state,
                        snackbar = remember { EssageSnackbarHostState() },
                        onOpenConversation = { _, _ -> },
                        onNewMessage = {},
                        onOpenSettings = {},
                        onOpenSearch = {},
                        onOpenArchived = {},
                        onSelectFilter = {},
                        onLongPress = {},
                        onArchive = {},
                        onDelete = {},
                        selection = if (selecting) ThreadSelection(active = true, ids = state.items.take(2).mapTo(HashSet()) { it.threadId }) else ThreadSelection.None,
                        docked = docked,
                    )
                },
                money = {},
            )
        }
        if (atEnd) {
            compose.onNode(hasScrollToIndexAction()).performTouchInput { repeat(4) { swipeUp() } }
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(path("$name-end"))
        }
    }

    @Test
    fun inboxWithTheDock() = inbox("money-inbox", atEnd = true)

    @Test
    @Config(qualifiers = PERSIAN)
    fun inboxWithTheDockPersian() = inbox("money-inbox-fa", persian = true)

    @Test
    fun inboxWithTheDockLargestText() = inbox("money-inbox-large", fontScale = 1.3f, textScale = 1.15f, atEnd = true)

    @Test
    fun inboxSelecting() = inbox("money-inbox-selecting", selecting = true)

    /** With Financials off the first screen is the inbox and nothing else. */
    @Test
    fun offThereIsNoDock() {
        home("money-home-off", tab = HomeTab.Financials, financials = false)
        compose.onNodeWithText("Financials").assertDoesNotExist()
        compose.onNodeWithText("Messages").assertDoesNotExist()
        assertTrue(docks.isNotEmpty() && docks.none { it })
    }

    private fun settings(name: String, persian: Boolean = false, settings: AppSettings = AppSettings()) = snap(name, rtl = persian) {
        val business = book(persian)
        // As found, before anyone said which account is a business's.
        val state = MoneyState(
            MoneyBooks.build(business.book.entries.map { MoneyBooks.Record(it.messageId, it.threadId, "", it.atMillis, it.movement) }, business.data.copy(business = emptyMap()), zone, options),
            business.data,
            business.faces,
        )
        SettingsPageContent(SettingsPage.Money, settings, SettingsSystem(), SettingsActions(), onBack = {}, money = if (settings.money) state else MoneyState.EMPTY)
    }

    @Test
    @Config(qualifiers = "w412dp-h2500dp-xhdpi")
    fun settings() = settings("money-settings")

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h2500dp-xhdpi")
    fun settingsPersian() = settings("money-settings-fa", persian = true)

    @Test
    fun settingsOff() {
        settings("money-settings-off", settings = AppSettings(money = false))
        compose.onNodeWithText("Rules").assertDoesNotExist()
    }

    private fun page(name: String, page: MoneyPage, persian: Boolean = false) = snap(name, rtl = persian) { MoneyPageContent(page, book(persian), now) }

    @Test
    @Config(qualifiers = TALL)
    fun categoriesPage() = page("money-categories", MoneyPage.Categories)

    @Test
    fun rulesPage() = page("money-rules", MoneyPage.Rules)

    @Test
    @Config(qualifiers = PERSIAN)
    fun rulesPagePersian() = page("money-rules-fa", MoneyPage.Rules, persian = true)

    @Test
    fun limitsPage() = page("money-limits", MoneyPage.Limits)

    @Test
    @Config(qualifiers = PERSIAN)
    fun limitsPagePersian() = page("money-limits-fa", MoneyPage.Limits, persian = true)

    @Test
    @Config(qualifiers = TALL)
    fun categorySheet() = snap("money-category") {
        val data = book(false).data
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SheetSurface { CategorySheet(data.categories.first { it.id == "c-1" }, data, {}, {}) }
        }
    }

    @Test
    fun accountSheet() = snap("money-account") {
        val state = book(false)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            SheetSurface { AccountSheet(state.book.accounts.first(), state.faces.values.first()) { _, _, _ -> } }
        }
    }

    @Test
    fun monthStart() = snap("money-month-start", screen = true) { MonthStartDialog(1, {}) {} }

    private fun card(incoming: Boolean = false, chosen: String? = null, persian: Boolean = false, asks: Boolean = true): MoneyCard {
        val data = MoneyData()
        val movement = BankMovement(Bank.Saman, "1", incoming, 12_400_000, null, if (incoming) Kind.Other else Kind.Purchase)
        return MoneyCard.Movement(
            setOf(2), BankFace(if (persian) "بانک سامان" else "Saman Bank"), incoming, 12_400_000,
            if (incoming) 173_600_000 else 186_000_000, if (incoming) 186_000_000 else 173_600_000, movement.kind,
            payee = if (chosen == null) null else if (persian) "کتاب‌فروشی برگ" else "Barg Bookstore",
            ask = MoneyAsk(listOf("k"), MoneyBooks.suggest(movement, now, data), MoneyBooks.offered(incoming, data), data.categories.firstOrNull { it.id == chosen }).takeIf { asks },
        )
    }

    private val labels = ArrayList<String>()
    private val edited = ArrayList<String>()
    private var gone = false

    private fun popup(name: String, card: MoneyCard, rtl: Boolean = false, fontScale: Float = 1f) = snap(name, rtl = rtl, fontScale = fontScale, advanceMillis = 1_800) {
        Box(Modifier.fillMaxWidth().statusBarsPadding()) {
            PopupCard(PopupContent.Money(card), onDismissed = { gone = true }, onLabel = { _, category -> labels += category.id }, monthOf = { _, _ -> "2.4M this month, with this one" }, onEdit = { edited += it })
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
    fun theDotsOpenThePaymentInTheApp() {
        popup("money-card-dots", card())
        compose.onNodeWithContentDescription("More").performClick()
        assertEquals(listOf("k"), edited)
    }

    @Test
    fun changeShowsEveryCategoryInPlace() {
        popup("money-card-before-change", card(chosen = "shopping"))
        compose.onNodeWithText("Change").performClick()
        compose.mainClock.advanceTimeBy(900)
        shot("money-card-change")
        compose.onNodeWithText("Health").performClick()
        assertEquals(listOf("health"), labels)
    }

    /** Several deposits are one answer, and there is no one movement to open. */
    @Test
    fun aNightsSalesAreLabelledTogether() {
        val data = MoneyData()
        val movement = BankMovement(Bank.Saman, "1", true, 80_000_000, null)
        val account = MoneyCard.Overnight.Account(BankFace("Saman Bank"), 80_000_000, 3, 120_000_000, 200_000_000)
        val ask = MoneyAsk(listOf("a", "b", "c"), MoneyBooks.suggest(movement, now, data), MoneyBooks.offered(true, data))
        popup("money-card-night", MoneyCard.Overnight(setOf(1, 2, 3), listOf(account), ask))
        compose.onNodeWithContentDescription("More").performClick()
        compose.mainClock.advanceTimeBy(900)
        assertTrue(edited.isEmpty())
        compose.onNodeWithText("Interest").performClick()
        assertEquals(listOf("interest"), labels)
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
