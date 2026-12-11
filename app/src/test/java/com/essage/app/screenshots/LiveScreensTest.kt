package com.essage.app.screenshots

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import com.essage.app.conversation.ConversationEntry
import com.essage.app.conversation.ImageViewer
import com.essage.app.conversation.MessageSelection
import com.essage.app.onboarding.SetupStep
import com.essage.app.settings.AppLanguage
import com.essage.app.settings.AppSettings
import com.essage.app.settings.SettingsActions
import com.essage.app.settings.SettingsRootContent
import com.essage.app.settings.SettingsSystem
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.telephony.Attachment
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

/** Undo, second taps and the motion around them, in use. */
class LiveScreensTest(dark: Boolean) : ScreenshotTest(dark) {

    private fun shot(name: String) = compose.onRoot().captureRoboImage(path(name))

    private fun shots(name: String, count: Int, step: Long = 48) {
        for (frame in 1..count) {
            compose.mainClock.advanceTimeBy(step)
            // A layout between the frames: folding animations start in it.
            compose.waitForIdle()
            shot("$name-$frame")
        }
    }

    private fun list() = compose.onNode(hasScrollToIndexAction())

    private fun button(text: String) = compose.onNode(hasText(text) and hasClickAction())

    private fun gone(text: String) = compose.onNodeWithText(text).assertDoesNotExist()

    @Test
    fun sendNowAsksFirst() {
        val chat = LiveConversation(Fakes.scheduled)
        snap("live-send-now") { chat.Content() }
        compose.mainClock.autoAdvance = false
        button("Send now").performClick()
        shots("live-send-now", 6)
        // A double tap's second tap must not have answered.
        assertEquals(0, chat.sent)
        compose.mainClock.advanceTimeBy(400)
        button("Send now?").performClick()
        compose.mainClock.advanceTimeBy(400)
        assertEquals(1, chat.sent)
        gone("Send now?")
    }

    @Test
    fun sendNowForgetsTheQuestion() {
        val chat = LiveConversation(Fakes.scheduled)
        snap("live-send-now") { chat.Content() }
        compose.mainClock.autoAdvance = false
        button("Send now").performClick()
        compose.mainClock.advanceTimeBy(100)
        // Still the same double tap.
        button("Send now?").performClick()
        compose.mainClock.advanceTimeBy(3_600)
        button("Send now").assertIsDisplayed()
        assertEquals(0, chat.sent)
    }

    @Test
    fun canceledScheduledMessageComesBack() {
        val chat = LiveConversation(Fakes.scheduled)
        snap("live-cancel") { chat.Content() }
        val place = button("Cancel").fetchSemanticsNode().positionInRoot
        compose.mainClock.autoAdvance = false
        button("Cancel").performClick()
        compose.mainClock.advanceTimeBy(600)
        shot("live-cancel-undo")
        gone(Fakes.scheduled[0].text)
        button("Undo").performClick()
        compose.mainClock.advanceTimeBy(800)
        assertEquals(Fakes.scheduled, chat.scheduled)
        // In view, not under the composer where the list would leave it.
        assertEquals(place, button("Cancel").fetchSemanticsNode().positionInRoot)
        assertEquals(0, chat.discarded)
    }

    @Test
    fun canceledScheduledMessageStaysCanceled() {
        val chat = LiveConversation(Fakes.scheduled)
        snap("live-cancel") { chat.Content() }
        compose.mainClock.autoAdvance = false
        button("Cancel").performClick()
        compose.mainClock.advanceTimeBy(7_000)
        gone("Undo")
        assertEquals(1, chat.discarded)
    }

    @Test
    fun unblockedNumberComesBack() {
        snap("live-blocked") { LiveBlocked(listOf("+15550100001", "+15550100002")) }
        compose.onNodeWithText("+15550100001", substring = true).assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onAllNodes(hasText("Unblock") and hasClickAction())[0].performClick()
        compose.mainClock.advanceTimeBy(600)
        shot("live-blocked-undo")
        button("Undo").performClick()
        compose.mainClock.advanceTimeBy(800)
        assertEquals(2, compose.onAllNodes(hasText("Unblock") and hasClickAction()).fetchSemanticsNodes().size)
    }

    @Test
    fun titleTakesTheInboxBackUp() {
        val inbox = LiveInbox(LiveInbox.threads(8))
        snap("live-title") { inbox.Content() }
        // At rest the bar's title is only there for the eye to come: nothing to tap.
        compose.onNode(hasText("Messages") and hasClickAction()).assertDoesNotExist()
        list().performScrollToIndex(40)
        compose.waitForIdle()
        button("Messages").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("All", useUnmergedTree = true).assertIsDisplayed()
        compose.onNode(hasText("Messages") and hasClickAction()).assertDoesNotExist()
    }

    /** The question reaches over the title's place: a tap there answers it and goes nowhere. */
    @Test
    fun titleStaysOutOfTheQuestionsWay() {
        val inbox = LiveInbox(LiveInbox.threads(4))
        snap("live-title-question") { inbox.Content() }
        list().performScrollToIndex(12)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Mark all read").performClick()
        compose.mainClock.advanceTimeBy(800)
        compose.onNode(hasText("Messages") and hasClickAction()).assertDoesNotExist()
        compose.onNodeWithContentDescription("Mark all as read?").performClick()
        compose.mainClock.advanceTimeBy(800)
        assertEquals(0, inbox.unread)
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
    }

    @Test
    fun barNamesTheFilter() {
        val inbox = LiveInbox(LiveInbox.threads(14))
        snap("live-filter") { inbox.Content() }
        list().performScrollToIndex(2)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        button("Codes").performClick()
        shots("live-filter", 6)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        shot("live-filter-done")
        // The chip, and the bar's title.
        assertEquals(2, compose.onAllNodes(hasText("Codes") and hasClickAction()).fetchSemanticsNodes().size)
        compose.onNode(hasText("Messages") and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun settingsSearchInTheBar() {
        snap("live-settings") { Settings() }
        compose.onNodeWithContentDescription("Search settings").assertDoesNotExist()
        list().performScrollToIndex(3)
        compose.waitForIdle()
        shot("live-settings-bar")
        compose.onNodeWithContentDescription("Search settings").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsFocused()
        compose.onNodeWithContentDescription("Search settings").assertDoesNotExist()
    }

    @Test
    fun settingsTitleOnlyScrolls() {
        snap("live-settings") { Settings() }
        list().performScrollToIndex(3)
        compose.waitForIdle()
        button("Settings").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsDisplayed().assertIsNotFocused()
    }

    @Composable
    private fun Settings() = SettingsRootContent(
        settings = AppSettings(),
        system = SettingsSystem(sims = Fakes.twoSims, language = AppLanguage.System, version = "0.0.3 (1013)"),
        actions = SettingsActions(onOpenStarred = {}, onOpenSpamFilters = {}),
        onBack = {},
        setupPending = SetupStep.entries.take(2),
    )

    private var closed = 0

    private fun viewer() {
        snap("live-viewer", screen = true) {
            ImageViewer(Attachment(Fakes.IMAGE_URI, "image/jpeg", "market.jpg"), onShare = {}, onDismiss = { closed++ })
        }
    }

    private fun picture() = compose.onNodeWithContentDescription("market.jpg")

    private fun pull(by: Offset, steps: Int, stepMillis: Long, holdMillis: Long = 0) = picture().performTouchInput {
        down(center)
        repeat(steps) { moveBy(by / steps.toFloat(), delayMillis = stepMillis) }
        if (holdMillis > 0) repeat(3) { moveBy(Offset.Zero, delayMillis = holdMillis) }
        up()
    }

    @Test
    fun pictureLeavesWhenPulledDown() {
        viewer()
        pull(Offset(0f, 700f), steps = 20, stepMillis = 16, holdMillis = 100)
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun pictureLeavesWhenFlicked() {
        viewer()
        pull(Offset(0f, 260f), steps = 5, stepMillis = 8)
        compose.waitForIdle()
        assertEquals(1, closed)
    }

    @Test
    fun pictureStaysAfterASmallPullUpwardOrSideways() {
        viewer()
        pull(Offset(0f, 200f), steps = 20, stepMillis = 16, holdMillis = 100)
        pull(Offset(0f, -700f), steps = 20, stepMillis = 16)
        pull(Offset(700f, 60f), steps = 20, stepMillis = 16)
        compose.waitForIdle()
        assertEquals(0, closed)
    }

    @Test
    fun zoomedPicturePansInstead() {
        viewer()
        picture().performTouchInput {
            down(center)
            up()
            advanceEventTime(80)
            down(center)
            up()
        }
        compose.waitForIdle()
        pull(Offset(0f, 700f), steps = 10, stepMillis = 16)
        compose.waitForIdle()
        assertEquals(0, closed)
    }

    @Test
    fun pinchIsNotAPull() {
        viewer()
        picture().performTouchInput {
            down(0, center)
            down(1, center + Offset(0f, 100f))
            repeat(10) {
                moveBy(0, Offset(0f, 40f), delayMillis = 16)
                moveBy(1, Offset(0f, 60f), delayMillis = 0)
            }
            up(0)
            up(1)
        }
        compose.waitForIdle()
        assertEquals(0, closed)
    }

    @Test
    fun countsRoll() {
        val inbox = LiveInbox(LiveInbox.threads(1).filterNot { it.isSpam })
        snap("live-counts") { inbox.Content() }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { inbox.setUnread(4, 6) }
        shots("live-counts-up", 5, step = 32)
        compose.mainClock.advanceTimeBy(1_000)
        compose.runOnIdle {
            inbox.setUnread(4, 0)
            inbox.setUnread(3, 0)
        }
        shots("live-counts-read", 6, step = 32)
        compose.mainClock.advanceTimeBy(1_000)
        shot("live-counts-done")
        compose.onNodeWithText("All caught up").assertIsDisplayed()
    }

    @Test
    fun singleActionsFoldAway() {
        val keys = Fakes.oneToOneEntries.filterIsInstance<ConversationEntry.Bubble>().map { it.key }
        val chat = LiveConversation()
        chat.selection = MessageSelection(setOf(keys[0]))
        snap("live-selection") { chat.Content() }
        compose.onNodeWithContentDescription("Reply").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { chat.selection = MessageSelection(setOf(keys[0], keys[1])) }
        shots("live-selection", 6)
        compose.mainClock.advanceTimeBy(1_000)
        shot("live-selection-two")
        compose.onNodeWithContentDescription("Reply").assertDoesNotExist()
        compose.onNodeWithContentDescription("Details").assertDoesNotExist()
        compose.onNodeWithContentDescription("Copy").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "+fa")
    fun persian() {
        val chat = LiveConversation(Fakes.scheduled)
        snap("live-fa", rtl = true) { chat.Content() }
        compose.mainClock.autoAdvance = false
        button("ارسال فوری").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("live-fa-ask")
        button("لغو").performClick()
        compose.mainClock.advanceTimeBy(800)
        shot("live-fa-undo")
    }

    /** Longest filter name in the bar, with both slots taken, at the largest text. */
    @Test
    fun longTitleKeepsClearOfTheButtons() {
        var title by mutableStateOf("Messages")
        snap("live-bar-long", fontScale = 1.5f, textScale = 1.15f) {
            GlassTopBar(
                title = title,
                collapse = { 1f },
                onTitleClick = {},
                navigation = { GlyphButton(type = GlyphType.Search, label = "a", onClick = {}) },
                actions = {
                    GlyphButton(type = GlyphType.Read, label = "b", onClick = {})
                    GlyphButton(type = GlyphType.Settings, label = "c", onClick = {})
                },
            )
        }
        compose.runOnIdle { title = "Transactions and more" }
        compose.waitForIdle()
        shot("live-bar-long-after")
    }
}
