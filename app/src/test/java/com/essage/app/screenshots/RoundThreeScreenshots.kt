package com.essage.app.screenshots

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.remember
import com.essage.app.conversation.ConversationActions
import com.essage.app.conversation.ConversationContent
import com.essage.app.conversation.ConversationEntries
import com.essage.app.conversation.ConversationViewState
import com.essage.app.conversation.Quotes
import com.essage.app.conversation.ReplyTarget
import com.essage.app.details.DetailsActions
import com.essage.app.details.DetailsContent
import com.essage.app.details.DetailsHeader
import com.essage.app.details.DetailsState
import com.essage.app.details.ThreadContent
import com.essage.app.lock.LockScreen
import com.essage.app.settings.AppLanguage
import com.essage.app.settings.AppSettings
import com.essage.app.settings.BackupSectionContent
import com.essage.app.settings.BackupState
import com.essage.app.settings.SettingsContent
import com.essage.core.data.ConversationFlags
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.otp.OtpDetector
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessageStatus
import org.junit.Test
import org.robolectric.annotation.Config

/** Round three: conversation details, replies, the lock screen, and the new settings, in English and Persian. */
class RoundThreeScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private val detailsActions = DetailsActions(
        onCall = {}, onContact = {}, onCopy = {}, onRename = {}, onToggleMute = {}, onTogglePin = {},
        onToggleArchive = {}, onNotifications = {}, onBubble = {}, onBlock = {}, onSpam = {}, onDelete = {},
        onMember = {}, onOpenMedia = {}, onOpenFile = {}, onOpenLink = {},
    )

    private val groupMessages by lazy {
        val out = Direction.Outgoing
        listOf(
            Fakes.message("Who's bringing what on Saturday?", 30 * Fakes.DAY, address = "+15551230002"),
            Fakes.message("", 20 * Fakes.DAY, mms = true, attachments = listOf(Attachment(Fakes.IMAGE_URI, "image/jpeg", "a.jpg"))),
            Fakes.message("", 10 * Fakes.DAY, mms = true, attachments = listOf(Attachment(Fakes.IMAGE_URI_2, "image/jpeg", "b.jpg"))),
            Fakes.message("", 9 * Fakes.DAY, mms = true, attachments = listOf(Attachment(Fakes.IMAGE_URI_3, "image/jpeg", "c.jpg"))),
            Fakes.message("Menu is here https://www.example.com/menu and tickets at https://tickets.example.org/event/42", 5 * Fakes.DAY, out, MessageStatus.Delivered),
            Fakes.message("", 2 * Fakes.DAY, mms = true, attachments = listOf(Attachment("content://fake/file/1", "application/pdf", "Itinerary.pdf"))),
        )
    }

    private fun details(name: String, rtl: Boolean = false, group: Boolean = true) = snap(name, rtl = rtl) {
        val people = if (group) {
            listOf(Fakes.person("Mara Okafor", "+15551230001"), Fakes.person("Jonas Weber", "+15551230002"), Fakes.person(null, "+15551230003"))
        } else {
            listOf(Fakes.person("Mara Okafor", "+15551230001"))
        }
        val membersTitle = people.joinToString(", ") { it.label }
        DetailsContent(
            threadId = 7,
            membersHint = people.size,
            state = DetailsState(
                header = DetailsHeader(
                    title = if (group) "Saturday brunch" else membersTitle,
                    membersTitle = membersTitle,
                    name = if (group) "Saturday brunch" else null,
                    recipients = people,
                    addresses = people.map { it.address },
                ),
                flags = ConversationFlags(7, "k", pinnedAtMillis = 1L),
                content = ThreadContent.of(groupMessages),
            ),
            actions = detailsActions,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
        )
    }

    @Test
    @Config(qualifiers = TALL)
    fun detailsGroup() = details("details-group")

    @Test
    @Config(qualifiers = TALL)
    fun detailsOneToOne() = details("details-1to1", group = false)

    @Test
    @Config(qualifiers = "fa-ldrtl$TALL_SUFFIX")
    fun detailsPersian() = details("details-group-fa", rtl = true)

    private val noActions = ConversationActions(
        onBack = {}, onOpenMenu = {}, onUnblock = {}, onAllowExact = {},
        onSendScheduledNow = {}, onEditScheduled = {}, onCancelScheduled = {},
        onLongPressMessage = {}, onRetry = {}, onCopyCode = {}, onOpenAttachment = {},
        onDownload = {}, onChip = {}, onDraftChange = {}, onAttach = {}, onRemoveAttachment = {},
        onChooseSim = {}, onSend = {}, onSchedule = {}, onReply = {},
    )

    @Test
    fun replies() = snap("conversation-replies") {
        val out = Direction.Outgoing
        val messages = listOf(
            Fakes.message("Are we still on for brunch on Saturday? I can book the table by the window", 40 * Fakes.MINUTE),
            Fakes.message("Also, did you get the tickets?", 38 * Fakes.MINUTE),
            Fakes.message(Quotes.compose(Quotes.snippet("Are we still on for brunch on Saturday? I can book the table by the window"), "Yes! Window table please"), 20 * Fakes.MINUTE, out, MessageStatus.Delivered),
            Fakes.message(Quotes.compose("Yes! Window table please", "Done, see you at 11"), 5 * Fakes.MINUTE),
        )
        val entries = ConversationEntries.build(messages, OtpDetector::detect, OtpDetector.POPUP_THRESHOLD).asReversed()
        ConversationContent(
            state = ConversationViewState(
                threadId = 1, membersHint = 1, header = Fakes.oneToOneHeader, entries = entries,
                sims = emptyList(), subscriptionId = 1, mutedUntil = null, blocked = false, scheduled = emptyList(),
                replies = emptyList(), summary = null, draft = "", attachments = emptyList(), canScheduleExact = true,
                now = Fakes.now, searchQuery = null, flashKey = null,
                replyTo = ReplyTarget("sms-1", "Also, did you get the tickets?", "Mara Okafor"),
            ),
            listState = rememberLazyListState(),
            snackbar = remember { EssageSnackbarHostState() },
            actions = noActions,
        )
    }

    @Test
    fun lock() = snap("lock") { LockScreen(onUnlock = {}) }

    @Test
    @Config(qualifiers = "fa-ldrtl$PIXEL_SUFFIX")
    fun lockPersian() = snap("lock-fa", rtl = true) { LockScreen(onUnlock = {}) }

    private fun settings(name: String, rtl: Boolean) = snap(name, rtl = rtl) {
        SettingsContent(
            settings = AppSettings(appLock = true),
            canOverlay = true,
            isDefault = true,
            sims = emptyList(),
            version = "0.0.1-dev",
            onUpdate = {},
            onBack = {},
            onOpenBlocked = {},
            onOpenScheduled = {},
            onAllowOverlay = {},
            onTestPopup = {},
            onMakeDefault = {},
            backupSection = {
                BackupSectionContent(state = BackupState.Idle, includeMedia = false, onIncludeMediaChange = {}, onExport = {}, onImport = {}, onCancel = {}, onDismiss = {})
            },
            language = AppLanguage.System,
        )
    }

    @Test
    @Config(qualifiers = "w412dp-h4200dp-xxhdpi")
    fun settingsAll() = settings("settings-round3", rtl = false)

    @Test
    @Config(qualifiers = "fa-ldrtl-w412dp-h4200dp-xxhdpi")
    fun settingsPersian() = settings("settings-round3-fa", rtl = true)
}

private const val TALL_SUFFIX = "-w412dp-h2400dp-xxhdpi"
private const val PIXEL_SUFFIX = "-w412dp-h915dp-xxhdpi"
