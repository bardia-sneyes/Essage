package com.essage.app.screenshots

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.test.espresso.Espresso
import com.essage.app.inbox.ArchivedContent
import com.essage.app.inbox.ThreadSelection
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** The menu of a held thread, selecting several, and the bulk menu, in use. */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
class ThreadMenuTest(dark: Boolean) : ScreenshotTest(dark) {

    private fun shot(name: String) = captureScreenRoboImage(path(name))

    private fun shots(name: String, count: Int, step: Long = 48) {
        for (frame in 1..count) {
            compose.mainClock.advanceTimeBy(step)
            compose.waitForIdle()
            shot("$name-$frame")
        }
    }

    private fun row(title: String) = compose.onNode(hasText(title) and hasClickAction())

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun hold(title: String) = row(title).performTouchInput { longClick() }

    private fun inbox(name: String, rtl: Boolean = false, fontScale: Float = 1f): LiveInbox {
        val inbox = LiveInbox(if (rtl) Fakes.inboxPersian.pinned + Fakes.inboxPersian.items else Fakes.inboxPinned + Fakes.inboxItems)
        snap(name, rtl = rtl, fontScale = fontScale) { inbox.Content() }
        return inbox
    }

    private fun select(vararg titles: String) {
        hold(titles.first())
        button("Select").performClick()
        compose.waitForIdle()
        titles.drop(1).forEach { row(it).performClick() }
        compose.waitForIdle()
    }

    @Test
    fun heldThreadOpensItsMenu() {
        val inbox = inbox("menu")
        compose.mainClock.autoAdvance = false
        hold("GOOGLE")
        shots("menu-open", 8)
        compose.mainClock.advanceTimeBy(1_000)
        shot("menu-open-done")
        button("Copy code 482913").performClick()
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(listOf("copy 482913 3"), inbox.done)
        compose.onNodeWithText("Archive").assertDoesNotExist()
    }

    @Test
    fun groupsHaveNoSenderToBlock() {
        inbox("menu")
        hold("Jonas, Ines, Theo")
        compose.waitForIdle()
        shot("menu-group")
        button("Delete").assertIsDisplayed()
        compose.onNodeWithText("Report spam").assertDoesNotExist()
        compose.onNodeWithText("Block").assertDoesNotExist()
    }

    @Test
    fun muteTurnsThePage() {
        val inbox = inbox("menu")
        hold("BANK")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        button("Mute").performClick()
        shots("menu-mute", 5)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        shot("menu-mute-done")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        button("Mute").performClick()
        compose.waitForIdle()
        button("8 hours").performClick()
        compose.waitForIdle()
        assertEquals(listOf("mute EightHours 7"), inbox.done)
    }

    @Test
    fun backLeavesThePageThenTheMenuThenSelecting() {
        val inbox = inbox("menu")
        hold("BANK")
        compose.waitForIdle()
        button("Block").performClick()
        compose.waitForIdle()
        shot("menu-block")
        Espresso.pressBack()
        compose.waitForIdle()
        button("Select").assertIsDisplayed()
        Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithText("Select").assertDoesNotExist()
        select("BANK")
        assertTrue(inbox.selection.active)
        Espresso.pressBack()
        compose.waitForIdle()
        assertEquals(ThreadSelection.None, inbox.selection)
    }

    @Test
    fun blockedSenderCanBeUnblocked() {
        val inbox = inbox("menu")
        hold("BANK")
        compose.waitForIdle()
        button("Block").performClick()
        compose.waitForIdle()
        button("Block").performClick()
        compose.waitForIdle()
        hold("BANK")
        compose.waitForIdle()
        button("Unblock").performClick()
        compose.waitForIdle()
        assertEquals(listOf("block false 7", "unblock 7"), inbox.done)
    }

    @Test
    fun selectSpreadsTheChecks() {
        val inbox = inbox("select")
        hold("GOOGLE")
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        button("Select").performClick()
        shots("select", 12)
        compose.mainClock.advanceTimeBy(1_000)
        shot("select-one")
        assertEquals(setOf(3L), inbox.selection.ids)
        row("BANK").performClick()
        shots("select-next", 5)
        compose.mainClock.advanceTimeBy(1_000)
        row("Jonas, Ines, Theo").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        shot("select-three")
        compose.onNodeWithText("3 selected").assertIsDisplayed()
        compose.onNode(hasText("BANK") and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("New message").assertDoesNotExist()
        compose.onNodeWithContentDescription("Done selecting").performClick()
        shots("select-end", 6)
        compose.mainClock.advanceTimeBy(1_000)
        shot("select-ended")
        button("New message").assertIsDisplayed()
        assertEquals(ThreadSelection.None, inbox.selection)
    }

    @Test
    fun bulkMenuActsOnAllAndAsksBeforeDeleting() {
        val inbox = inbox("bulk")
        select("GOOGLE", "Jonas, Ines, Theo", "BANK")
        compose.mainClock.autoAdvance = false
        button("Bulk actions").performClick()
        shots("bulk-open", 8)
        compose.mainClock.advanceTimeBy(1_000)
        shot("bulk-open-done")
        compose.onNodeWithText("Pin").assertDoesNotExist()
        compose.onNodeWithText("Select").assertDoesNotExist()
        button("Delete").performClick()
        shots("bulk-ask", 5)
        assertEquals(emptyList<String>(), inbox.done)
        compose.mainClock.advanceTimeBy(500)
        shot("bulk-ask-done")
        button("Delete 3 conversations?").performClick()
        compose.mainClock.advanceTimeBy(1_500)
        shot("bulk-deleted")
        assertEquals(listOf("delete 3,4,7"), inbox.done)
        assertEquals(ThreadSelection.None, inbox.selection)
        button("Undo").performClick()
        compose.mainClock.advanceTimeBy(1_500)
        row("GOOGLE").assertIsDisplayed()
    }

    @Test
    fun bulkBlockLeavesGroupsOut() {
        val inbox = inbox("bulk")
        select("GOOGLE", "Jonas, Ines, Theo", "BANK")
        button("Bulk actions").performClick()
        compose.waitForIdle()
        button("Block").performClick()
        compose.waitForIdle()
        shot("bulk-block")
        button("Block & delete").performClick()
        compose.waitForIdle()
        assertEquals(listOf("block true 3,7"), inbox.done)
    }

    @Test
    fun allAndNone() {
        val inbox = inbox("all")
        select("GOOGLE")
        compose.onNodeWithContentDescription("Select all").performClick()
        compose.waitForIdle()
        shot("all-selected")
        assertEquals((Fakes.inboxPinned + Fakes.inboxItems).filterNot { it.isSpam }.map { it.threadId }.toSet(), inbox.selection.ids)
        compose.onNodeWithContentDescription("Deselect all").performClick()
        compose.waitForIdle()
        shot("all-none")
        assertTrue(inbox.selection.active)
        button("Bulk actions").assertIsNotEnabled()
    }

    /** Switching filter keeps selecting, but never with a thread that is out of sight. */
    @Test
    fun filterDropsWhatItHides() {
        val inbox = inbox("filter")
        select("GOOGLE", "BANK")
        compose.onNode(hasText("Codes") and hasClickAction()).performClick()
        compose.waitForIdle()
        assertEquals(setOf(3L), inbox.selection.ids)
        compose.onNode(hasText("Transactions") and hasClickAction()).performClick()
        compose.waitForIdle()
        assertTrue(inbox.selection.active)
        assertEquals(0, inbox.selection.count)
    }

    @Test
    fun drawingDownTheChecksSelects() {
        val inbox = inbox("drag")
        select("GOOGLE")
        val from = row("Jonas, Ines, Theo").fetchSemanticsNode().boundsInRoot
        val to = row("BANK").fetchSemanticsNode().boundsInRoot
        compose.onNode(hasScrollToIndexAction()).performTouchInput {
            val x = 30 * density
            down(Offset(x, from.center.y))
            val steps = 12
            repeat(steps) { moveBy(Offset(0f, (to.center.y - from.center.y) / steps)) }
            up()
        }
        compose.waitForIdle()
        shot("drag-done")
        assertEquals(setOf(3L, 4L, 5L, 7L), inbox.selection.ids)
    }

    @Test
    @Config(qualifiers = "+fa")
    fun persian() {
        inbox("menu-fa", rtl = true)
        hold("BANK-MELLAT")
        compose.waitForIdle()
        shot("menu-fa-open")
        button("انتخاب").performClick()
        compose.waitForIdle()
        row("علی رضایی").performClick()
        compose.waitForIdle()
        shot("menu-fa-select")
        button("کارهای گروهی").performClick()
        compose.waitForIdle()
        shot("menu-fa-bulk")
    }

    /** Lying down with large text, the menu is taller than the screen: it scrolls to its last row. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    fun lyingDownTheMenuScrolls() {
        val inbox = LiveInbox(Fakes.inboxItems)
        snap("menu-land", fontScale = 1.3f) { inbox.Content() }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        compose.waitForIdle()
        hold("GOOGLE")
        compose.waitForIdle()
        shot("menu-land-open")
        button("Delete").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("delete 3"), inbox.done)
    }

    /** The archive has its own swipes and no button of its own, and the same menu. */
    @Test
    fun archive() {
        var selection by mutableStateOf(ThreadSelection.None)
        var acting = emptyList<Long>()
        snap("archive-select") {
            ArchivedContent(
                state = Fakes.inboxPopulated,
                snackbar = remember { EssageSnackbarHostState() },
                onBack = {},
                onOpenConversation = {},
                onLongPress = { selection = ThreadSelection.startWith(it.threadId) },
                onUnarchive = {},
                onDelete = {},
                selection = selection,
                onSelectionChange = { selection = it },
                onBulkActions = { items -> acting = items.map { it.threadId } },
            )
        }
        compose.onNodeWithText("Bulk actions").assertDoesNotExist()
        hold("PROMO")
        compose.waitForIdle()
        row("Old landlord").performClick()
        compose.waitForIdle()
        shot("archive-selected")
        button("Bulk actions").performClick()
        assertEquals(listOf(20L, 21L), acting)
    }
}
