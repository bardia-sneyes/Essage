package com.essage.app.conversation

import android.content.ActivityNotFoundException
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.ActiveConversation
import com.essage.app.PendingShare
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.app.ui.EssageDialog
import com.essage.app.util.SharedFiles
import com.essage.app.util.SmsCounter
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
import com.essage.app.util.copySensitive
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.OutgoingAttachment
import com.essage.core.telephony.SimCard
import kotlinx.coroutines.launch
import java.io.IOException

@Composable
fun ConversationScreen(
    threadId: Long,
    addresses: List<String>,
    initialDraft: String?,
    /** Take the pictures parked in [PendingShare] into the composer. */
    withShared: Boolean,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val viewModel: ConversationViewModel = viewModel {
        ConversationViewModel(
            threadId = threadId,
            fallbackAddresses = addresses,
            initialDraft = initialDraft,
            initialAttachments = if (withShared) PendingShare.take() else emptyList(),
            telephony = app.telephony,
            preferredSubscriptionId = { app.settings.current.preferredSubscriptionId },
        )
    }
    val header by viewModel.header.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val sims by viewModel.sims.collectAsStateWithLifecycle()
    val subscriptionId by viewModel.subscriptionId.collectAsStateWithLifecycle()
    val simMarkers = remember(sims) { SimChoice.markers(sims) }
    val haptics = rememberEssageHaptics()
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Message?>(null) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    // Pending MMS expiry is judged against this; refreshed whenever the list changes.
    val now = remember(entries) { System.currentTimeMillis() }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(ConversationViewModel.MAX_ATTACHMENTS),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addAttachments(
                uris.map { uri ->
                    OutgoingAttachment(uri, context.contentResolver.getType(uri) ?: "image/jpeg")
                },
            )
        }
    }

    // Copies an MMS part somewhere another app may read it, then hands it over.
    fun handOff(attachment: Attachment, share: Boolean) {
        scope.launch {
            try {
                val uri = SharedFiles.export(context, attachment.uri.toUri(), attachment.contentType, attachment.name)
                val intent = if (share) {
                    SharedFiles.shareIntent(uri, attachment.contentType)
                } else {
                    SharedFiles.viewIntent(uri, attachment.contentType)
                }
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                viewModel.showError("No app can open ${kindLabel(attachment.contentType).lowercase()} files")
            } catch (e: IOException) {
                Log.w("Conversation", "Could not export attachment", e)
                viewModel.showError("Can't read this attachment")
            }
        }
    }

    LifecycleResumeEffect(threadId) {
        ActiveConversation.threadId = threadId
        viewModel.setVisible(true)
        viewModel.refreshSims()
        app.notifier.cancelThread(threadId)
        onPauseOrDispose {
            if (ActiveConversation.threadId == threadId) ActiveConversation.threadId = null
            viewModel.setVisible(false)
        }
    }

    val listState = rememberLazyListState()
    val newestKey = entries?.firstOrNull()?.key
    LaunchedEffect(newestKey) {
        // Stay pinned to the newest message unless the user scrolled back through history.
        if (newestKey != null && listState.firstVisibleItemIndex <= 2) listState.animateScrollToItem(0)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        BackTopBar(
            title = header.title.ifEmpty { "Conversation" },
            subtitle = header.subtitle.takeIf { it.isNotEmpty() && it != header.title },
            onBack = onBack,
        )

        Box(Modifier.weight(1f)) {
            val list = entries
            if (list != null && list.isEmpty()) {
                Text(
                    text = "NO MESSAGES YET",
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.contentMuted,
                    modifier = Modifier
                        .align(Alignment.Center),
                )
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.m),
            ) {
                items(
                    items = list.orEmpty(),
                    key = { it.key },
                    contentType = { if (it is ConversationEntry.Day) "day" else "bubble" },
                ) { entry ->
                    Box(Modifier.animateItem()) {
                        when (entry) {
                            is ConversationEntry.Day -> DaySeparator(entry.millis)
                            is ConversationEntry.Bubble -> MessageBubble(
                                entry = entry,
                                simMarkers = simMarkers,
                                now = now,
                                onLongPress = {
                                    haptics.press()
                                    selected = entry.message
                                },
                                onRetry = { viewModel.retry(entry.message) },
                                onCopyCode = { code ->
                                    copySensitive(context, code)
                                    haptics.confirm()
                                },
                                onOpenAttachment = { attachment ->
                                    if (attachment.isImage) viewing = attachment else handOff(attachment, share = false)
                                },
                                onDownload = { viewModel.download(entry.message) },
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(visible = error != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(EssageTheme.colors.danger)
                    .clickable { viewModel.clearError() }
                    .padding(horizontal = EssageTheme.spacing.l, vertical = EssageTheme.spacing.s),
            ) {
                Text(
                    text = (error ?: "").uppercase(),
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.onDanger,
                )
            }
        }

        Rule()
        Composer(
            draft = viewModel.draft,
            onDraftChange = viewModel::updateDraft,
            attachments = viewModel.attachments,
            onAttach = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onRemoveAttachment = viewModel::removeAttachment,
            mms = viewModel.attachments.isNotEmpty() || header.isGroup,
            sims = sims,
            subscriptionId = subscriptionId,
            onNextSim = { viewModel.chooseSim(SimChoice.next(sims, subscriptionId)) },
            canSend = header.addresses.isNotEmpty(),
            onSend = viewModel::send,
        )
    }

    viewing?.let { attachment ->
        ImageViewer(
            attachment = attachment,
            onShare = { handOff(attachment, share = true) },
            onDismiss = { viewing = null },
        )
    }

    selected?.let { message ->
        EssageDialog(
            title = if (message.isMms) "MMS" else "Message",
            message = message.body.take(140).ifEmpty { null },
            onDismiss = { selected = null },
        ) {
            EssageButton(
                text = "Delete",
                style = EssageButtonStyle.Outline,
                onClick = {
                    viewModel.delete(message)
                    selected = null
                },
            )
            val firstMedia = message.attachments.firstOrNull()
            if (firstMedia != null) {
                EssageButton(
                    text = "Share",
                    style = EssageButtonStyle.Outline,
                    onClick = {
                        handOff(firstMedia, share = true)
                        selected = null
                    },
                )
            }
            if (message.body.isNotEmpty()) {
                EssageButton(
                    text = "Copy",
                    onClick = {
                        copyPlain(context, message.body)
                        haptics.confirm()
                        selected = null
                    },
                )
            }
        }
    }
}

@Composable
private fun DaySeparator(millis: Long) {
    val spacing = EssageTheme.spacing
    val now = remember { System.currentTimeMillis() }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Rule(Modifier.weight(1f), thickness = EssageTheme.stroke.hairline)
        Text(
            text = TimeFormat.dayLabel(millis, now).uppercase(),
            style = EssageTheme.typography.label,
            color = EssageTheme.colors.contentMuted,
        )
        Rule(Modifier.weight(1f), thickness = EssageTheme.stroke.hairline)
    }
}

@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    attachments: List<OutgoingAttachment>,
    onAttach: () -> Unit,
    onRemoveAttachment: (OutgoingAttachment) -> Unit,
    /** Goes out as MMS (pictures or a group), so the SMS counter doesn't apply. */
    mms: Boolean,
    sims: List<SimCard>,
    subscriptionId: Int,
    onNextSim: () -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val count = remember(draft) { SmsCounter.count(draft) }
    Column(
        Modifier
            .fillMaxWidth()
            .background(EssageTheme.colors.background)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        if (attachments.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = spacing.l, end = spacing.l, top = spacing.m),
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                attachments.forEach { attachment ->
                    ComposerAttachment(
                        model = attachment.uri,
                        isVideo = attachment.contentType.startsWith("video/"),
                        onRemove = { onRemoveAttachment(attachment) },
                    )
                }
            }
        }
        if (sims.size > 1) {
            val sim = sims.firstOrNull { it.subscriptionId == subscriptionId } ?: sims.first()
            Row(
                Modifier.padding(start = spacing.l, end = spacing.l, top = spacing.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Text("FROM", style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
                SimChip(sim = sim, onClick = onNextSim)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.s, end = spacing.s, top = spacing.s, bottom = spacing.s),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            GlyphButton(
                type = GlyphType.Image,
                label = "Attach pictures or video",
                onClick = onAttach,
                modifier = Modifier.padding(bottom = spacing.xs),
            )
            Column(Modifier.weight(1f)) {
                EssageTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = if (mms) "MMS" else "Message",
                    singleLine = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 160.dp),
                )
                // Only worth showing once the text is long enough to split.
                if (!mms && (draft.length > 100 || count.segments > 1)) {
                    Spacer(Modifier.height(spacing.xxs))
                    Text(
                        text = "${count.remaining} / ${count.segments}" + if (count.unicode) " · UNICODE" else "",
                        style = EssageTheme.typography.caption,
                        color = EssageTheme.colors.contentMuted,
                    )
                }
            }
            EssageButton(
                text = "Send",
                onClick = onSend,
                style = EssageButtonStyle.Accent,
                enabled = canSend && (draft.isNotBlank() || attachments.isNotEmpty()),
            )
        }
    }
}

/** The SIM the next message leaves from, in the system's SIM color. Tap for the other one. */
@Composable
private fun SimChip(sim: SimCard, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val haptics = rememberEssageHaptics()
    Row(
        Modifier
            .border(EssageTheme.stroke.regular, colors.line)
            .clickable(role = Role.Button) {
                haptics.tick()
                onClick()
            }
            .semantics { contentDescription = "Sending from ${sim.label}, tap to switch SIM" }
            .padding(horizontal = spacing.s, vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Box(
            Modifier
                .size(10.dp)
                .background(Color(sim.color))
                .border(EssageTheme.stroke.hairline, colors.line),
        )
        Text(
            text = (SimChoice.slotLabel(sim) + " · " + sim.label).uppercase(),
            style = EssageTheme.typography.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Status label under a run of outgoing messages. */
internal fun statusLabel(status: MessageStatus): String? = when (status) {
    MessageStatus.Received -> null
    MessageStatus.Sending -> "SENDING"
    MessageStatus.Sent -> "SENT"
    MessageStatus.Delivered -> "DELIVERED"
    MessageStatus.Failed -> "FAILED · TAP TO RETRY"
}
