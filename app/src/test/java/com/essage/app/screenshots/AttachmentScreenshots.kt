package com.essage.app.screenshots

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.essage.app.attachments.AttachmentMedia
import com.essage.app.attachments.AudioPlayback
import com.essage.app.attachments.ContactCard
import com.essage.app.attachments.LocalAttachmentMedia
import com.essage.app.attachments.LocationText
import com.essage.app.attachments.VCard
import com.essage.app.attachments.VoiceRecording
import com.essage.app.conversation.AttachmentTile
import com.essage.app.conversation.ConversationActions
import com.essage.app.conversation.ConversationContent
import com.essage.app.conversation.ConversationEntry
import com.essage.app.conversation.ConversationViewState
import com.essage.app.attachments.LocationPart
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.OutgoingAttachment
import org.junit.Test
import org.robolectric.annotation.Config

/** The attachment sheet, voice recording and the bubbles for audio, contact, file and location parts. */
class AttachmentScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    private val actions = ConversationActions(
        onBack = {}, onOpenMenu = {}, onUnblock = {}, onAllowExact = {},
        onSendScheduledNow = {}, onEditScheduled = {}, onCancelScheduled = {},
        onLongPressMessage = {}, onRetry = {}, onCopyCode = {}, onOpenAttachment = {},
        onDownload = {}, onChip = {}, onDraftChange = {}, onAttach = {}, onRemoveAttachment = {},
        onChooseSim = {}, onSend = {}, onSchedule = {}, onReply = {},
        onVoiceStart = {},
    )

    private val voice = Attachment("content://fake/voice/1", "audio/amr", "Voice_1.amr")
    private val voice2 = Attachment("content://fake/voice/2", "audio/amr", "Voice_2.amr")
    private val contact = Attachment("content://fake/contact/1", "text/x-vcard", "Sam Rivera.vcf")
    private val pdf = Attachment("content://fake/file/1", "application/pdf", "Lease agreement 2026.pdf")
    private val location = LocationText.build(52.370216, 4.895168)

    private val media = object : AttachmentMedia {
        override val playback: State<AudioPlayback?> =
            mutableStateOf(AudioPlayback(voice.uri, playing = true, positionMillis = 7_000, durationMillis = 18_000))
        override fun toggle(uri: String) = Unit
        override fun seek(uri: String, fraction: Float) = Unit
        override suspend fun readText(uri: String): String? =
            if (uri == contact.uri) VCard.build(ContactCard("Sam Rivera", listOf("+1 555-010-4477", "+15550104478"))) else null
        override suspend fun sizeOf(uri: String): Long? = if (uri == pdf.uri) 184_320 else null
        override suspend fun durationOf(uri: String): Long? = if (uri == voice2.uri) 42_000 else 18_000
    }

    private fun bubble(message: com.essage.core.telephony.Message, showMeta: Boolean = true) =
        ConversationEntry.Bubble(message = message, code = null, showMeta = showMeta)

    private val entries: List<ConversationEntry> by lazy {
        val out = Direction.Outgoing
        listOf(
            bubble(Fakes.message("", 50 * Fakes.MINUTE, mms = true, attachments = listOf(voice))),
            bubble(Fakes.message("Here's the lease, page 3 has the parking bit", 40 * Fakes.MINUTE, mms = true, attachments = listOf(pdf))),
            bubble(Fakes.message("", 30 * Fakes.MINUTE, out, MessageStatus.Delivered, mms = true, attachments = listOf(voice2))),
            bubble(Fakes.message("", 20 * Fakes.MINUTE, mms = true, attachments = listOf(contact))),
            bubble(Fakes.message(location, 5 * Fakes.MINUTE, out, MessageStatus.Delivered)),
        ).asReversed()
    }

    private val base = ConversationViewState(
        threadId = 1,
        membersHint = 1,
        header = Fakes.oneToOneHeader,
        entries = emptyList(),
        sims = emptyList(),
        subscriptionId = 1,
        mutedUntil = null,
        blocked = false,
        scheduled = emptyList(),
        replies = emptyList(),
        summary = null,
        draft = "",
        attachments = emptyList(),
        canScheduleExact = true,
        now = Fakes.now,
        searchQuery = null,
        flashKey = null,
    )

    private fun conversation(name: String, state: ConversationViewState, rtl: Boolean = false) = snap(name, rtl = rtl) {
        CompositionLocalProvider(LocalAttachmentMedia provides media) {
            ConversationContent(
                state = state,
                listState = rememberLazyListState(),
                snackbar = remember { EssageSnackbarHostState() },
                actions = actions,
            )
        }
    }

    private fun parts(name: String, content: @Composable () -> Unit) = snap(name) {
        CompositionLocalProvider(LocalAttachmentMedia provides media) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                content()
            }
        }
    }

    @Test
    fun sheet() = conversation("attachment-sheet", base.copy(entries = entries, attachSheetOpen = true))

    @Test
    @Config(qualifiers = PERSIAN)
    fun sheetRtl() = conversation("attachment-sheet-rtl", base.copy(entries = entries, attachSheetOpen = true), rtl = true)

    @Test
    fun recording() = conversation(
        "attachment-voice-recording",
        base.copy(
            entries = entries,
            recording = VoiceRecording(
                elapsedMillis = 7_400,
                levels = List(30) { i -> (0.2f + 0.7f * kotlin.math.abs(kotlin.math.sin(i * 0.55f))).coerceIn(0f, 1f) },
            ),
        ),
    )

    @Test
    fun recordingHandsFree() = conversation(
        "attachment-voice-recording-locked",
        base.copy(entries = entries, recording = VoiceRecording(elapsedMillis = 12_000, levels = List(20) { 0.3f + (it % 5) * 0.12f }, locked = true)),
    )

    @Test
    fun mediaBubbles() = conversation("attachment-bubbles", base.copy(entries = entries))

    @Test
    @Config(qualifiers = PERSIAN)
    fun mediaBubblesRtl() = conversation("attachment-bubbles-rtl", base.copy(entries = entries), rtl = true)

    @Test
    fun composerWithFiles() = conversation(
        "attachment-composer-files",
        base.copy(
            entries = entries,
            draft = "The lease and Sam's number",
            attachments = listOf(
                OutgoingAttachment(Uri.parse(pdf.uri), pdf.contentType, pdf.name),
                OutgoingAttachment(Uri.parse(contact.uri), contact.contentType, contact.name),
                OutgoingAttachment(Uri.parse(voice.uri), voice.contentType, voice.name),
            ),
        ),
    )

    @Test
    fun audioBubble() = parts("attachment-audio-bubble") {
        AttachmentTile(attachment = voice, onClick = {}, onLongClick = {})
        AttachmentTile(attachment = voice2, onClick = {}, onLongClick = {})
    }

    @Test
    fun contactChip() = parts("attachment-contact-chip") {
        AttachmentTile(attachment = contact, onClick = {}, onLongClick = {})
    }

    @Test
    fun fileChip() = parts("attachment-file-chip") {
        AttachmentTile(attachment = pdf, onClick = {}, onLongClick = {})
    }

    @Test
    fun locationCard() = parts("attachment-location-card") {
        LocationPart(body = location, onLongClick = {})
    }
}
