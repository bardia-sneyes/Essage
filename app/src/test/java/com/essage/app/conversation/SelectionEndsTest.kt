package com.essage.app.conversation

import android.app.Application
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.Intelligence
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.Recipient
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "fa")
/** Ending selection mode (Copy, Forward, Close...) must not crash while the bubbles move back. */
class SelectionEndsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun selectingAndClearingRedrawsCleanly() {
        val latin = "یادآوری پرداخت قبض\nشماره قبض 123456789\nپشتیبانی 02100000000"
        // The same text with Persian digits.
        val persian = latin.map { if (it in '0'..'9') ('۰' + (it - '0')) else it }.joinToString("")
        val now = System.currentTimeMillis()
        val messages = listOf(
            Message(1, 1, "+989120000000", latin, now - 60_000, Direction.Incoming, MessageStatus.Received, true, false, -1),
            Message(2, 1, "+989120000000", persian, now - 30_000, Direction.Incoming, MessageStatus.Received, true, false, -1),
        )
        val header = ConversationHeader(title = "+989120000000", subtitle = "", addresses = listOf("+989120000000"), recipients = listOf(Recipient("+989120000000", null, null)))
        val zone = ZoneId.systemDefault()
        val entries = ConversationEntries.build(
            messages = messages,
            detect = OtpDetector::detect,
            threshold = OtpDetector.POPUP_THRESHOLD,
            zone = zone,
            senderLabel = null,
            extract = { Intelligence.extract(it.body, it.address) },
            chips = { m, found -> ExtractionActions.chipsFor(found, m.body, header.title, LocalDateTime.now(), zone) },
        ).asReversed()
        val actions = ConversationActions(
            onBack = {}, onOpenMenu = {}, onUnblock = {}, onAllowExact = {},
            onSendScheduledNow = {}, onEditScheduled = {}, onCancelScheduled = {},
            onLongPressMessage = {}, onRetry = {}, onCopyCode = {}, onOpenAttachment = {},
            onDownload = {}, onChip = {}, onDraftChange = {}, onAttach = {}, onRemoveAttachment = {},
            onChooseSim = {}, onSend = {}, onSchedule = {}, onReply = {},
        )
        var selection by mutableStateOf(MessageSelection.None)
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                EssageTheme {
                    ConversationContent(
                        state = ConversationViewState(
                            threadId = 1, membersHint = 1, header = header, entries = entries, sims = emptyList(),
                            subscriptionId = -1, mutedUntil = null, blocked = false, scheduled = emptyList(), replies = emptyList(),
                            summary = null, draft = "", attachments = emptyList(), canScheduleExact = true, now = now,
                            searchQuery = null, flashKey = null, selection = selection,
                        ),
                        listState = rememberLazyListState(),
                        snackbar = remember { EssageSnackbarHostState() },
                        actions = actions,
                    )
                }
            }
        }
        compose.waitForIdle()
        for (m in messages) {
            selection = MessageSelection.None.longPress(ConversationEntries.keyOf(m))
            compose.waitForIdle()
            // The bubbles' inset springs back to zero and dips just below it on the way.
            selection = MessageSelection.None
            compose.waitForIdle()
        }
        selection = MessageSelection(messages.map { ConversationEntries.keyOf(it) }.toSet())
        compose.waitForIdle()
        selection = MessageSelection.None
        compose.waitForIdle()
    }
}
