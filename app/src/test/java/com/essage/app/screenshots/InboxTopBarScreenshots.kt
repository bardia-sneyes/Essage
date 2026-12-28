package com.essage.app.screenshots

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.essage.app.inbox.InboxContent
import com.essage.app.search.SearchContent
import com.essage.app.search.SearchUiState
import com.essage.app.ui.LocalNavAnimatedScope
import com.essage.app.ui.LocalSharedTransitionScope
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.theme.EssageMotion
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

/** The inbox's bar in use: search moving into it on scroll, and "Mark all read" asking first. */
class InboxTopBarScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private var marked = 0
    private var searches = 0
    private var opened = 0
    private var wallets = 0

    @Composable
    private fun Inbox(persian: Boolean = false, codes: Int = 0, money: Boolean = false, onOpenSearch: () -> Unit = { searches++ }) {
        val base = if (persian) Fakes.inboxPersian else Fakes.inboxPopulated
        // Enough rows to scroll the header away.
        val rows = List(4) { copy ->
            base.items.map { it.copy(conversation = it.conversation.copy(threadId = it.threadId + 1_000L * copy)) }
        }.flatten()
        var state by remember { mutableStateOf(base.copy(items = rows, unreadThreads = 3)) }
        InboxContent(
            state = state,
            snackbar = remember { EssageSnackbarHostState() },
            onOpenConversation = { _, _ -> },
            onNewMessage = {},
            onOpenSettings = {},
            onOpenSearch = onOpenSearch,
            onOpenArchived = {},
            onSelectFilter = {},
            onLongPress = {},
            onArchive = {},
            onDelete = {},
            onMarkAllRead = {
                marked++
                state = state.copy(unreadThreads = 0)
            },
            discounts = codes,
            onOpenDiscounts = { opened++ },
            money = money,
            onOpenMoney = { wallets++ },
        )
    }

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun shot(name: String) = compose.onRoot().captureRoboImage(path(name))

    private fun gone(label: String) = compose.onNodeWithContentDescription(label).assertDoesNotExist()

    @Test
    fun searchMovesIntoTheBar() {
        snap("inbox-bar-rest") { Inbox() }
        gone(SEARCH)
        compose.mainClock.autoAdvance = false
        list().performScrollToIndex(6)
        for (frame in 1..6) {
            compose.mainClock.advanceTimeBy(48)
            shot("inbox-bar-search-$frame")
        }
        compose.mainClock.autoAdvance = true
        compose.onNodeWithContentDescription(SEARCH).assertIsDisplayed().performClick()
        assertEquals(1, searches)
        shot("inbox-bar-search")
        list().performScrollToIndex(0)
        compose.waitForIdle()
        gone(SEARCH)
    }

    @Test
    @Config(qualifiers = "+fa")
    fun persianMirrorsTheBar() {
        snap("inbox-bar-rest-fa", rtl = true) { Inbox(persian = true) }
        list().performScrollToIndex(6)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("جست‌وجو").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("خواندن همه").performClick()
        compose.mainClock.advanceTimeBy(900)
        compose.onNodeWithContentDescription("همه خوانده شوند؟").assertIsDisplayed()
        shot("inbox-bar-ask-fa")
    }

    /** Only there while there are codes, and it comes and goes without moving the settings button. */
    @Test
    fun discountsAreInTheBarWhileThereAreCodes() {
        var codes by mutableStateOf(0)
        snap("inbox-bar-codes-none") { Inbox(codes = codes) }
        gone(CODES)
        val settings = compose.onNodeWithContentDescription("Settings").getBoundsInRoot()
        codes = 3
        compose.waitForIdle()
        compose.onNodeWithContentDescription(CODES).assertIsDisplayed().performClick()
        assertEquals(1, opened)
        assertEquals(settings, compose.onNodeWithContentDescription("Settings").getBoundsInRoot())
        shot("inbox-bar-codes")
        compose.mainClock.autoAdvance = false
        list().performScrollToIndex(6)
        for (frame in 1..6) {
            compose.mainClock.advanceTimeBy(48)
            shot("inbox-bar-codes-scroll-$frame")
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        // The compact title needs the room.
        gone(CODES)
        shot("inbox-bar-codes-scrolled")
        list().performScrollToIndex(0)
        compose.waitForIdle()
        compose.onNodeWithContentDescription(CODES).assertIsDisplayed()
        askWithCodes("inbox-bar-codes-ask", MARK)
    }

    @Test
    @Config(qualifiers = "+fa")
    fun persianDiscountsInTheBar() {
        snap("inbox-bar-codes-fa", rtl = true) { Inbox(persian = true, codes = 12) }
        askWithCodes("inbox-bar-codes-ask-fa", "خواندن همه")
    }

    @Test
    fun largestTextLeavesRoomForDiscounts() {
        snap("inbox-bar-codes-largest", fontScale = 1.5f, textScale = 1.15f) { Inbox(codes = 128) }
        askWithCodes("inbox-bar-codes-ask-largest", MARK)
    }

    @Test
    fun moneyIsInTheBarBesideDiscounts() {
        snap("inbox-bar-money") { Inbox(codes = 3, money = true) }
        compose.onNodeWithContentDescription("Financials").assertIsDisplayed().performClick()
        assertEquals(1, wallets)
        askWithCodes("inbox-bar-money-ask", MARK)
    }

    @Test
    @Config(qualifiers = "+fa")
    fun persianMoneyInTheBar() {
        snap("inbox-bar-money-fa", rtl = true) { Inbox(persian = true, codes = 12, money = true) }
        askWithCodes("inbox-bar-money-ask-fa", "خواندن همه")
    }

    @Test
    fun largestTextLeavesRoomForMoney() {
        snap("inbox-bar-money-largest", fontScale = 1.5f, textScale = 1.15f) { Inbox(codes = 128, money = true) }
        askWithCodes("inbox-bar-money-ask-largest", MARK)
    }

    private fun askWithCodes(name: String, mark: String) {
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(mark).performClick()
        compose.mainClock.advanceTimeBy(900)
        shot(name)
    }

    @Test
    fun largestTextLeavesRoomForSearch() {
        snap("inbox-bar-rest-largest", fontScale = 1.5f, textScale = 1.15f) { Inbox() }
        list().performScrollToIndex(6)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(MARK).performClick()
        compose.mainClock.advanceTimeBy(900)
        shot("inbox-bar-ask-largest")
    }

    @Test
    fun markAllAsksThenActs() {
        snap("inbox-bar-mark-rest") { Inbox() }
        list().performScrollToIndex(6)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(MARK).performClick()
        for (frame in 1..8) {
            compose.mainClock.advanceTimeBy(48)
            shot("inbox-bar-ask-$frame")
        }
        assertEquals(0, marked)
        compose.onNodeWithContentDescription(ASK).performClick()
        assertEquals(1, marked)
        for (frame in 1..4) {
            compose.mainClock.advanceTimeBy(48)
            shot("inbox-bar-marked-$frame")
        }
        compose.mainClock.advanceTimeBy(1_000)
        gone(ASK)
        gone(MARK)
    }

    @Test
    fun theQuestionGivesUpAfterThreeSeconds() {
        snap("inbox-bar-mark-rest") { Inbox() }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(MARK).performClick()
        compose.mainClock.advanceTimeBy(2_900)
        compose.onNodeWithContentDescription(ASK).assertIsDisplayed()
        shot("inbox-bar-ask-top")
        compose.mainClock.advanceTimeBy(150)
        for (frame in 1..6) {
            shot("inbox-bar-reset-$frame")
            compose.mainClock.advanceTimeBy(48)
        }
        gone(ASK)
        compose.onNodeWithContentDescription(MARK).assertIsDisplayed()
        assertEquals(0, marked)
    }

    @Test
    fun aDoubleTapDoesNotAnswer() {
        snap("inbox-bar-mark-rest") { Inbox() }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription(MARK).performClick()
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithContentDescription(ASK).performClick()
        compose.mainClock.advanceTimeBy(500)
        assertEquals(0, marked)
        compose.onNodeWithContentDescription(ASK).performClick()
        assertEquals(1, marked)
    }

    /** The bar's button stretches into the search field, and the field goes back into the button. */
    @Test
    fun searchOpensFromTheBarAndReturnsToIt() = searchAndBack("bar", scrolled = true)

    /** The same with a query typed: its clear button goes along. */
    @Test
    fun aTypedQueryGoesBackIntoTheBar() = searchAndBack("bar-typed", scrolled = true, query = "dad")

    /** At the top of the list the pill does it, as ever. */
    @Test
    fun searchOpensFromThePillAndReturnsToIt() = searchAndBack("pill", scrolled = false)

    @OptIn(ExperimentalSharedTransitionApi::class)
    private fun searchAndBack(name: String, scrolled: Boolean, query: String = "") {
        lateinit var nav: NavHostController
        snap("inbox-$name-nav-rest") {
            nav = rememberNavController()
            SharedTransitionLayout {
                CompositionLocalProvider(LocalSharedTransitionScope provides this) {
                    NavHost(
                        nav,
                        startDestination = "inbox",
                        enterTransition = { slideInHorizontally(EssageMotion.transition()) { it } },
                        exitTransition = { slideOutHorizontally(EssageMotion.transition()) { -it / 4 } },
                        popEnterTransition = { slideInHorizontally(EssageMotion.transition()) { -it / 4 } },
                        popExitTransition = { slideOutHorizontally(EssageMotion.transition()) { it } },
                    ) {
                        composable("inbox") {
                            CompositionLocalProvider(LocalNavAnimatedScope provides this) { Inbox(onOpenSearch = { nav.navigate("search") }) }
                        }
                        composable("search") {
                            CompositionLocalProvider(LocalNavAnimatedScope provides this) {
                                SearchContent(state = SearchUiState(query = query), onBack = {}, onQueryChange = {}, onOpenConversation = { _, _, _, _ -> })
                            }
                        }
                    }
                }
            }
        }
        if (scrolled) list().performScrollToIndex(6)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        val entry = if (scrolled) compose.onNodeWithContentDescription(SEARCH) else compose.onNodeWithText("Search messages")
        entry.performClick()
        for (frame in 1..8) {
            compose.mainClock.advanceTimeBy(48)
            shot("inbox-$name-open-$frame")
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.runOnUiThread { nav.popBackStack() }
        for (frame in 1..8) {
            compose.mainClock.advanceTimeBy(48)
            shot("inbox-$name-return-$frame")
        }
        compose.mainClock.advanceTimeBy(1_500)
        entry.assertIsDisplayed()
        shot("inbox-$name-returned")
    }

    private companion object {
        const val SEARCH = "Search"
        const val CODES = "Discount codes: 3"
        const val MARK = "Mark all read"
        const val ASK = "Mark all as read?"
    }
}
