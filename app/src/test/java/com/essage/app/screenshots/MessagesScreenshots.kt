package com.essage.app.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.essage.app.conversation.ConversationActions
import com.essage.app.conversation.ConversationContent
import com.essage.app.conversation.ConversationEntries
import com.essage.app.conversation.ConversationEntry
import com.essage.app.conversation.ConversationViewModel
import com.essage.app.conversation.ConversationViewState
import com.essage.app.conversation.DetailLabels
import com.essage.app.conversation.MessageDetailRows
import com.essage.app.conversation.MessageDetailsCard
import com.essage.app.conversation.MessageSelection
import com.essage.app.conversation.SelectionActions
import com.essage.app.inbox.InboxContent
import com.essage.app.inbox.InboxDrafts
import com.essage.app.inbox.InboxUiState
import com.essage.app.starred.StarredContent
import com.essage.core.data.Draft
import com.essage.core.data.ParticipantKey
import com.essage.core.data.StarredMessage
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.telephony.MessageDetails
import org.junit.Test
import org.robolectric.annotation.Config

/** Selection mode, the details sheet, the starred list and an inbox row with a draft. */
class MessagesScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private val noSelection = SelectionActions({}, {}, {}, {}, {}, {}, {})

    private val actions = ConversationActions(
        onBack = {}, onOpenMenu = {}, onUnblock = {}, onAllowExact = {},
        onSendScheduledNow = {}, onEditScheduled = {}, onCancelScheduled = {},
        onLongPressMessage = {}, onRetry = {}, onCopyCode = {}, onOpenAttachment = {},
        onDownload = {}, onChip = {}, onDraftChange = {}, onAttach = {}, onRemoveAttachment = {},
        onChooseSim = {}, onSend = {}, onSchedule = {}, onReply = {},
        selection = noSelection,
    )

    private val bubbles get() = Fakes.oneToOneEntries.filterIsInstance<ConversationEntry.Bubble>()

    private fun keyOf(body: String) = ConversationEntries.keyOf(bubbles.first { it.message.body.startsWith(body) }.message)

    private fun selectionState(rtl: Boolean = false) = ConversationViewState(
        threadId = 1,
        membersHint = 1,
        header = Fakes.oneToOneHeader,
        entries = Fakes.oneToOneEntries,
        sims = Fakes.twoSims,
        subscriptionId = 1,
        mutedUntil = null,
        blocked = false,
        scheduled = emptyList(),
        replies = emptyList(),
        summary = null,
        draft = if (rtl) "" else "Bring the blue one",
        attachments = emptyList(),
        canScheduleExact = true,
        now = Fakes.now,
        searchQuery = null,
        flashKey = null,
        selection = MessageSelection(setOf(keyOf("Looks amazing"), keyOf("Can you bring"))),
        starredKeys = setOf(keyOf("Looks amazing"), keyOf("Hey! Are we")),
    )

    /** Two bubbles picked: checks beside every bubble, the count and actions in the header, a starred one. */
    @Test
    fun selectionMode() = snap("conversation-selection") {
        ConversationContent(
            state = selectionState(),
            listState = rememberLazyListState(),
            snackbar = remember { EssageSnackbarHostState() },
            actions = actions,
        )
    }

    @Test
    @Config(qualifiers = PERSIAN)
    fun selectionModeRtl() = snap("conversation-selection-rtl", rtl = true) {
        ConversationContent(
            state = selectionState(rtl = true),
            listState = rememberLazyListState(),
            snackbar = remember { EssageSnackbarHostState() },
            actions = actions,
        )
    }

    @Test
    fun detailsSheet() = detailsSheet("message-details")

    @Test
    @Config(qualifiers = PERSIAN)
    fun detailsSheetPersian() = detailsSheet("message-details-fa", rtl = true)

    private fun detailsSheet(name: String, rtl: Boolean = false) = snap(name, rtl = rtl) {
        val message = Fakes.message("Sending you the photos from last time", 40 * Fakes.MINUTE, mms = true, subscriptionId = 2)
        val rows = MessageDetailRows.build(
            message = message,
            details = MessageDetails(
                sentMillis = message.dateMillis - 9_000,
                receivedMillis = message.dateMillis,
                sizeBytes = 312_000,
                to = listOf("+15551230001", "+15551230004"),
            ),
            label = ConversationViewModel.senderLabels(Fakes.oneToOneHeader.recipients),
            threadAddresses = Fakes.oneToOneHeader.addresses,
            sims = Fakes.twoSims,
            labels = DetailLabels.localized(),
        )
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            MessageDetailsCard(
                rows = rows,
                preview = message.body,
                loading = false,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(8.dp),
            )
        }
    }

    private val starred = listOf(
        StarredMessage("sms-1", 1, false, 1, "+15551230001", "Mara Okafor", "Brunch at 11, then the market. I booked the table for 3 people", false, Fakes.now - 26 * Fakes.HOUR, Fakes.now),
        StarredMessage("sms-2", 2, false, 7, "BANK", "BANK", "Your card ending 1234 was replaced. New PIN arrives by post within 5 working days.", false, Fakes.now - 3 * Fakes.DAY, Fakes.now - Fakes.HOUR),
        StarredMessage("mms-3", 3, true, 4, "+15551230004", "Jonas, Ines, Theo", "Parking is at the north entrance", true, Fakes.now - 2 * Fakes.HOUR, Fakes.now - 2 * Fakes.HOUR),
        StarredMessage("mms-4", 4, true, 1, "+15551230001", "Mara Okafor", "", false, Fakes.now - 9 * Fakes.DAY, Fakes.now - 3 * Fakes.HOUR),
    )

    @Test
    fun starredScreen() = snap("starred") {
        StarredContent(starred = starred, now = Fakes.now, onBack = {}, onOpen = {}, onUnstar = {})
    }

    @Test
    fun starredEmpty() = snap("starred-empty") {
        StarredContent(starred = emptyList(), now = Fakes.now, onBack = {}, onOpen = {}, onUnstar = {})
    }

    @Test
    fun inboxWithDraft() = snap("inbox-draft") {
        val draft = Draft(
            threadId = 5,
            participantKey = ParticipantKey.of(listOf("+15559876543")),
            addresses = listOf("+15559876543"),
            text = "Could you leave it with the neighbour at number 12?",
            updatedAtMillis = Fakes.now - 30_000,
        )
        val state: InboxUiState = Fakes.inboxPopulated.copy(
            pinned = InboxDrafts.attach(Fakes.inboxPopulated.pinned, listOf(draft), resort = false),
            items = InboxDrafts.attach(Fakes.inboxPopulated.items, listOf(draft), resort = true),
        )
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
        )
    }
}
