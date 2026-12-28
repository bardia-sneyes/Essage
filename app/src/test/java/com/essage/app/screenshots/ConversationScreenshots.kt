package com.essage.app.screenshots

import android.net.Uri
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import com.essage.app.conversation.ChipAction
import com.essage.app.conversation.ConversationActions
import com.essage.app.conversation.ConversationContent
import com.essage.app.conversation.ConversationEntry
import com.essage.app.conversation.ConversationViewState
import com.essage.app.conversation.ImageViewer
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.ThreadSummary
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.OutgoingAttachment
import org.junit.Test
import org.robolectric.annotation.Config

class ConversationScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private val noActions = ConversationActions(
        onBack = {}, onOpenMenu = {}, onUnblock = {}, onAllowExact = {},
        onSendScheduledNow = {}, onEditScheduled = {}, onCancelScheduled = {},
        onLongPressMessage = {}, onRetry = {}, onCopyCode = {}, onOpenAttachment = {},
        onDownload = {}, onChip = {}, onDraftChange = {}, onAttach = {}, onRemoveAttachment = {},
        onChooseSim = {}, onSend = {}, onSchedule = {}, onReply = {},
    )

    private val summaryText = "Brunch Saturday at 11 for 3 people; Mara paid \$86.40 for tickets and asks for the blue umbrella."

    private val oneToOne = ConversationViewState(
        threadId = 1,
        membersHint = 1,
        header = Fakes.oneToOneHeader,
        entries = null,
        sims = Fakes.twoSims,
        subscriptionId = 1,
        mutedUntil = null,
        blocked = false,
        scheduled = Fakes.scheduled,
        replies = listOf("Sure, will do!", "On my way", "Thanks!"),
        summary = ThreadSummary(summaryText, Intelligence.extract(summaryText), emptyList()),
        draft = "",
        attachments = emptyList(),
        canScheduleExact = true,
        now = Fakes.now,
        searchQuery = null,
        flashKey = null,
    )

    private fun conversation(
        name: String,
        state: ConversationViewState,
        rtl: Boolean = false,
        fontScale: Float = 1f,
        textScale: Float = 1f,
    ) = snap(name, rtl = rtl, fontScale = fontScale, textScale = textScale) {
            ConversationContent(
                state = state,
                listState = rememberLazyListState(),
                snackbar = remember { EssageSnackbarHostState() },
                actions = noActions,
            )
        }

    /** Text size "Large" (1.15) on top of a large system font size (1.3): nothing may clip or overlap. */
    @Test
    fun oneToOneLargestText() = conversation(
        "conversation-largest-text",
        oneToOne.copy(entries = Fakes.oneToOneEntries),
        fontScale = 1.3f,
        textScale = 1.15f,
    )

    /** Outgoing states: not sent (tap to retry), waiting for service and sending, each with Cancel. */
    @Test
    fun sendingStates() = conversation(
        "conversation-sending",
        oneToOne.copy(entries = Fakes.sendingEntries, scheduled = emptyList(), replies = emptyList(), summary = null, sims = emptyList()),
    )

    /** Newest at the bottom: smart replies, delivered + failed + scheduled, SIM chip, summary bar. */
    @Test
    fun oneToOneNewest() = conversation("conversation-1to1", oneToOne.copy(entries = Fakes.oneToOneEntries))

    /** Scrolled back: the OTP with its COPY chip, extraction chips, the picture and pending MMS. */
    @Test
    fun oneToOneHistory() = snap("conversation-1to1-history") {
        ConversationContent(
            state = oneToOne.copy(entries = Fakes.oneToOneEntries, scheduled = emptyList()),
            listState = rememberLazyListState(initialFirstVisibleItemIndex = 5),
            snackbar = remember { EssageSnackbarHostState() },
            actions = noActions,
        )
    }

    @Test
    fun composerWithAttachments() = conversation(
        "conversation-composer-attachments",
        oneToOne.copy(
            entries = Fakes.oneToOneEntries,
            scheduled = emptyList(),
            summary = null,
            draft = "Here are the two photos from the market, the second one is my favourite",
            attachments = listOf(
                OutgoingAttachment(Uri.parse(Fakes.IMAGE_URI_2), "image/jpeg"),
                OutgoingAttachment(Uri.parse(Fakes.IMAGE_URI_3), "image/jpeg"),
            ),
        ),
    )

    @Test
    fun blockedMuted() = conversation(
        "conversation-blocked-muted",
        oneToOne.copy(
            entries = Fakes.oneToOneEntries,
            blocked = true,
            mutedUntil = Long.MAX_VALUE,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
            sims = emptyList(),
            canScheduleExact = false,
        ),
    )

    /** "Hide each message" took two texts out of the thread. */
    @Test
    fun hiddenBySpamFilters() = conversation(
        "conversation-hidden-spam",
        oneToOne.copy(
            entries = Fakes.oneToOneEntries,
            hiddenCount = 2,
            scheduled = emptyList(),
            summary = null,
        ),
    )

    @Test
    @Config(qualifiers = PERSIAN)
    fun hiddenBySpamFiltersRtl() = conversation(
        "conversation-hidden-spam-rtl",
        oneToOne.copy(entries = Fakes.oneToOneEntries, hiddenCount = 2, showHidden = true, scheduled = emptyList(), summary = null),
        rtl = true,
    )

    @Test
    fun loading() = conversation("conversation-loading", oneToOne.copy(summary = null, replies = emptyList(), scheduled = emptyList()))

    @Test
    fun empty() = conversation(
        "conversation-empty",
        oneToOne.copy(entries = emptyList(), summary = null, replies = emptyList(), scheduled = emptyList(), sims = emptyList()),
    )

    @Test
    fun group() = conversation(
        "conversation-group",
        oneToOne.copy(
            threadId = 4,
            membersHint = 3,
            header = Fakes.groupHeader,
            entries = Fakes.groupEntries,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
            sims = emptyList(),
        ),
    )

    @Test
    @Config(qualifiers = PERSIAN)
    fun persianRtl() = conversation(
        "conversation-persian-rtl",
        oneToOne.copy(
            threadId = 31,
            header = Fakes.persianHeader,
            entries = Fakes.persianEntries,
            scheduled = emptyList(),
            replies = listOf("باشه", "ممنون!", "الان میام"),
            summary = null,
            sims = Fakes.twoSims,
        ),
        rtl = true,
    )

    /** A short Persian draft starts at the field's right edge, with no gap. */
    @Test
    fun shortPersianDraft() = conversation(
        "conversation-short-fa-draft",
        oneToOne.copy(
            threadId = 33,
            header = Fakes.persianHeader,
            entries = Fakes.mixedEntries,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
            draft = "سلام",
        ),
    )

    /** A Persian bank text: no Copy or calendar chips, its date and time lines on the right. */
    @Test
    fun bankText() = conversation(
        "conversation-bank-fa",
        oneToOne.copy(
            threadId = 32,
            header = Fakes.bankHeader,
            entries = Fakes.bankEntries,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
        ),
    )

    /** A bank's payments with their labels: a split one and one that has none yet; other texts have no chip. */
    private fun bankLabels(name: String, split: String, none: String, persian: Boolean) {
        val labels = ArrayDeque(listOf(split, none))
        // Newest first: the last bubble is no payment.
        val entries = Fakes.bankEntries.asReversed().map { entry ->
            if (entry is ConversationEntry.Bubble && labels.isNotEmpty()) entry.copy(chips = listOf(ChipAction.Movement(labels.removeFirst(), "k"))) else entry
        }.asReversed()
        conversation(
            name,
            oneToOne.copy(threadId = 32, header = Fakes.bankHeader, entries = entries, scheduled = emptyList(), replies = emptyList(), summary = null),
            rtl = persian,
        )
    }

    @Test
    fun bankLabels() = bankLabels("conversation-bank-labels", "Groceries + Health and medicine for the family", "Add a label", persian = false)

    @Test
    @Config(qualifiers = PERSIAN)
    fun bankLabelsPersian() = bankLabels("conversation-bank-labels-fa", "خوراک و سوپرمارکت + سلامت", "افزودن برچسب", persian = true)

    /** An English phone, Persian chat: bubbles and the field run right to left, the emoji at the end. */
    @Test
    fun mixedDirectionsLtr() = conversation(
        "conversation-mixed-ltr",
        oneToOne.copy(
            threadId = 31,
            header = Fakes.persianHeader,
            entries = Fakes.mixedEntries,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
            draft = "من تا یه ساعت دیگه آزادم اگه خواستی یه زنگ بزن؟ 😊",
        ),
    )

    /** A Persian phone: the English bubble and draft still read left to right. */
    @Test
    @Config(qualifiers = PERSIAN)
    fun mixedDirectionsRtl() = conversation(
        "conversation-mixed-rtl",
        oneToOne.copy(
            threadId = 31,
            header = Fakes.persianHeader,
            entries = Fakes.mixedEntries,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
            draft = "See you at 5? 😊",
        ),
        rtl = true,
    )

    @Test
    fun reactions() = conversation(
        "conversation-reactions",
        oneToOne.copy(entries = Fakes.reactionEntries, scheduled = emptyList(), replies = emptyList(), summary = null),
    )

    @Test
    @Config(qualifiers = PERSIAN)
    fun reactionsRtl() = conversation(
        "conversation-reactions-rtl",
        oneToOne.copy(
            threadId = 32,
            header = Fakes.persianHeader,
            entries = Fakes.persianReactionEntries,
            scheduled = emptyList(),
            replies = emptyList(),
            summary = null,
        ),
        rtl = true,
    )

    @Test
    fun fontScale() = conversation(
        "conversation-fontscale-150",
        oneToOne.copy(entries = Fakes.oneToOneEntries),
        fontScale = 1.5f,
    )

    @Test
    fun imageViewer() = snap("image-viewer", screen = true) {
        ImageViewer(
            attachment = Attachment(Fakes.IMAGE_URI, "image/jpeg", "market.jpg"),
            onShare = {},
            onDismiss = {},
        )
    }
}
