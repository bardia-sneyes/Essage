package com.essage.app.conversation

import android.content.ActivityNotFoundException
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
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
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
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
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedElement
import com.essage.app.util.SharedFiles
import com.essage.app.util.SmsCounter
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
import com.essage.app.util.copySensitive
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.data.ScheduledMessage
import com.essage.core.intelligence.ThreadSummary
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.OutgoingAttachment
import com.essage.core.telephony.SimCard
import kotlinx.coroutines.delay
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
    /** Key of a message to scroll to and flash once, e.g. a search hit. */
    focusKey: String? = null,
    /** Text to highlight inside the bubbles (the search that led here). */
    searchQuery: String? = null,
    titleHint: String? = null,
    membersHint: Int = 0,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val viewModel: ConversationViewModel = viewModel {
        ConversationViewModel(
            threadId = threadId,
            fallbackAddresses = addresses,
            titleHint = titleHint,
            initialDraft = initialDraft,
            initialAttachments = if (withShared) PendingShare.take() else emptyList(),
            telephony = app.telephony,
            preferredSubscriptionId = { app.settings.current.preferredSubscriptionId },
            prefs = app.data.conversations,
            blocking = app.data.blocking,
            scheduler = app.data.scheduled,
            onThreadDeleted = app.notifier::cancelThread,
        )
    }
    val header by viewModel.header.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val sims by viewModel.sims.collectAsStateWithLifecycle()
    val subscriptionId by viewModel.subscriptionId.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val mutedUntil by viewModel.mutedUntil.collectAsStateWithLifecycle()
    val blocked by viewModel.blocked.collectAsStateWithLifecycle()
    val scheduled by viewModel.scheduled.collectAsStateWithLifecycle()
    val replies by viewModel.replies.collectAsStateWithLifecycle()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    var canScheduleExact by remember { mutableStateOf(true) }
    var showMenu by remember { mutableStateOf(false) }
    var showMute by remember { mutableStateOf(false) }
    var showBlock by remember { mutableStateOf(false) }
    // Schedule the draft (id null) or move an already scheduled message.
    var scheduling by remember { mutableStateOf<ScheduleTarget?>(null) }
    val haptics = rememberEssageHaptics()
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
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
        canScheduleExact = viewModel.canScheduleExact()
        app.notifier.cancelThread(threadId)
        onPauseOrDispose {
            if (ActiveConversation.threadId == threadId) ActiveConversation.threadId = null
            viewModel.setVisible(false)
        }
    }

    LaunchedEffect(error) {
        val message = error ?: return@LaunchedEffect
        try {
            snackbar.show(message, durationMillis = EssageSnackbarHostState.LONG_MILLIS, tone = SnackbarTone.Danger)
        } finally {
            // A newer error re-keys this effect; only clear the one that was shown.
            if (viewModel.error.value == message) viewModel.clearError()
        }
    }

    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        try {
            snackbar.show(message)
        } finally {
            if (viewModel.notice.value == message) viewModel.clearNotice()
        }
    }

    val onChip: (ChipAction) -> Unit = { chip ->
        haptics.confirm()
        when (val outcome = performChip(context, chip)) {
            is ChipOutcome.Copied -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                scope.launch { snackbar.show("Copied ${outcome.text}") }
            }
            is ChipOutcome.NoApp -> scope.launch { snackbar.show(outcome.message) }
            ChipOutcome.Launched -> Unit
        }
    }
    val requestSchedule: () -> Unit = {
        if (viewModel.draft.isBlank() && viewModel.attachments.isEmpty()) {
            scope.launch { snackbar.show("Type a message to schedule") }
        } else {
            scheduling = ScheduleTarget(id = null, currentMillis = null)
        }
    }
    val showExactNotice = scheduled.isNotEmpty() && !canScheduleExact
    // Rows below the newest message: the scheduled bubbles and their notice.
    val trailingRows = scheduled.size + if (showExactNotice) 1 else 0

    val listState = rememberLazyListState()
    val newestKey = entries?.firstOrNull()?.key
    var focusPending by rememberSaveable { mutableStateOf(focusKey != null) }
    var flashKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(newestKey) {
        val list = entries ?: return@LaunchedEffect
        if (focusPending) {
            focusPending = false
            val index = list.indexOfFirst { it.key == focusKey }
            if (index >= 0) {
                // Bottom-anchored list: land a couple of rows above the bottom edge, not on it.
                listState.scrollToItem((index + trailingRows - 2).coerceAtLeast(0))
                flashKey = focusKey
                return@LaunchedEffect
            }
        }
        // Stay pinned to the newest message unless the user scrolled back through history.
        // An instant jump: the new bubble animates itself in from the composer.
        if (newestKey != null && listState.firstVisibleItemIndex <= 2 + trailingRows) listState.scrollToItem(0)
    }
    LaunchedEffect(flashKey) {
        if (flashKey != null) {
            delay(FLASH_MILLIS)
            flashKey = null
        }
    }

    ConversationContent(
        state = ConversationViewState(
            threadId = threadId,
            membersHint = membersHint,
            header = header,
            entries = entries,
            sims = sims,
            subscriptionId = subscriptionId,
            mutedUntil = mutedUntil,
            blocked = blocked,
            scheduled = scheduled,
            replies = replies,
            summary = summary,
            draft = viewModel.draft,
            attachments = viewModel.attachments,
            canScheduleExact = canScheduleExact,
            now = now,
            searchQuery = searchQuery,
            flashKey = flashKey,
        ),
        listState = listState,
        snackbar = snackbar,
        actions = ConversationActions(
            onBack = onBack,
            onOpenMenu = { showMenu = true },
            onUnblock = viewModel::unblock,
            onAllowExact = {
                val intent = viewModel.exactAlarmSettingsIntent()
                if (intent != null) {
                    try {
                        context.startActivity(intent)
                    } catch (e: ActivityNotFoundException) {
                        Log.w("Conversation", "No exact alarm settings", e)
                    }
                }
            },
            onSendScheduledNow = { id ->
                haptics.confirm()
                viewModel.sendScheduledNow(id)
            },
            onEditScheduled = { message -> scheduling = ScheduleTarget(message.id, message.sendAtMillis) },
            onCancelScheduled = viewModel::cancelScheduled,
            onLongPressMessage = { message ->
                haptics.longPress()
                selected = message
            },
            onRetry = viewModel::retry,
            onCopyCode = { code ->
                copySensitive(context, code)
                haptics.confirm()
                // Android 13+ confirms copies itself; older versions get ours.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    scope.launch { snackbar.show("Code $code copied") }
                }
            },
            onOpenAttachment = { attachment ->
                if (attachment.isImage) viewing = attachment else handOff(attachment, share = false)
            },
            onDownload = viewModel::download,
            onChip = onChip,
            onDraftChange = viewModel::updateDraft,
            onAttach = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            },
            onRemoveAttachment = viewModel::removeAttachment,
            onNextSim = { viewModel.chooseSim(SimChoice.next(sims, subscriptionId)) },
            onSend = {
                haptics.confirm()
                viewModel.send()
            },
            onSchedule = requestSchedule,
            onReply = viewModel::useReply,
        ),
    )

    if (showMenu) {
        ConversationMenu(
            muted = mutedUntil != null,
            canBlock = header.addresses.size == 1,
            blocked = blocked,
            onDismiss = { showMenu = false },
            onSchedule = {
                showMenu = false
                requestSchedule()
            },
            onMute = {
                showMenu = false
                if (mutedUntil != null) viewModel.unmute() else showMute = true
            },
            onBlock = {
                showMenu = false
                if (blocked) viewModel.unblock() else showBlock = true
            },
        )
    }

    if (showMute) {
        MuteDialog(
            onDismiss = { showMute = false },
            onPick = { duration ->
                showMute = false
                viewModel.mute(duration)
            },
        )
    }

    if (showBlock) {
        BlockDialog(
            address = header.addresses.firstOrNull().orEmpty(),
            onDismiss = { showBlock = false },
            onBlock = { delete ->
                showBlock = false
                viewModel.block(deleteThread = delete, onDeleted = onBack)
            },
        )
    }

    scheduling?.let { target ->
        SchedulePickerDialog(
            title = if (target.id == null) "Schedule message" else "Move scheduled message",
            initialMillis = target.currentMillis,
            onDismiss = { scheduling = null },
            onPicked = { millis ->
                scheduling = null
                haptics.confirm()
                if (target.id == null) viewModel.schedule(millis) else viewModel.reschedule(target.id, millis)
            },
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

/** Everything the conversation screen draws, already loaded. */
internal data class ConversationViewState(
    val threadId: Long,
    /** Members known before the thread loads (from the inbox row), for the header monogram. */
    val membersHint: Int,
    val header: ConversationHeader,
    /** Newest first; null while loading. */
    val entries: List<ConversationEntry>?,
    val sims: List<SimCard>,
    val subscriptionId: Int,
    val mutedUntil: Long?,
    val blocked: Boolean,
    val scheduled: List<ScheduledMessage>,
    val replies: List<String>,
    val summary: ThreadSummary?,
    val draft: String,
    val attachments: List<OutgoingAttachment>,
    val canScheduleExact: Boolean,
    /** Pending MMS expiry and scheduled times are judged against this. */
    val now: Long,
    /** Text to highlight inside the bubbles. */
    val searchQuery: String?,
    /** The message briefly outlined in the accent (a search hit). */
    val flashKey: String?,
)

/** What the conversation screen's controls do; wired to the view model by [ConversationScreen]. */
internal class ConversationActions(
    val onBack: () -> Unit,
    val onOpenMenu: () -> Unit,
    val onUnblock: () -> Unit,
    val onAllowExact: () -> Unit,
    val onSendScheduledNow: (Long) -> Unit,
    val onEditScheduled: (ScheduledMessage) -> Unit,
    val onCancelScheduled: (Long) -> Unit,
    val onLongPressMessage: (Message) -> Unit,
    val onRetry: (Message) -> Unit,
    val onCopyCode: (String) -> Unit,
    val onOpenAttachment: (Attachment) -> Unit,
    val onDownload: (Message) -> Unit,
    val onChip: (ChipAction) -> Unit,
    val onDraftChange: (String) -> Unit,
    val onAttach: () -> Unit,
    val onRemoveAttachment: (OutgoingAttachment) -> Unit,
    val onNextSim: () -> Unit,
    val onSend: () -> Unit,
    val onSchedule: () -> Unit,
    val onReply: (String) -> Unit,
)

/** Header, banners, the bottom-anchored message list and the composer. Stateless apart from entrances. */
@Composable
internal fun ConversationContent(
    state: ConversationViewState,
    listState: LazyListState,
    snackbar: EssageSnackbarHostState,
    actions: ConversationActions,
) {
    val header = state.header
    val entries = state.entries
    val scheduled = state.scheduled
    val now = state.now
    val reduced = EssageTheme.reducedMotion
    val simMarkers = remember(state.sims) { SimChoice.markers(state.sims) }
    val showExactNotice = scheduled.isNotEmpty() && !state.canScheduleExact
    // Keys on screen when the thread first loaded; anything newer gets an entrance.
    val initialKeys = remember(entries == null) { entries?.mapTo(HashSet()) { it.key } }
    val entered = remember { HashSet<String>() }

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        val members = if (header.addresses.isNotEmpty()) header.addresses.size else state.membersHint
        val muteLabel = remember(state.mutedUntil) { MuteDuration.describe(state.mutedUntil, System.currentTimeMillis()) }
        val baseSubtitle = header.subtitle.takeIf { it.isNotEmpty() && it != header.title }
        BackTopBar(
            title = header.title.ifEmpty { "Conversation" },
            subtitle = listOfNotNull(baseSubtitle, muteLabel).joinToString(" · ").ifEmpty { null },
            onBack = actions.onBack,
            actions = {
                GlyphButton(type = GlyphType.More, label = "Conversation options", onClick = actions.onOpenMenu)
            },
            leading = {
                SharedElement(SharedKeys.monogram(state.threadId)) { shared ->
                    if (members > 1) {
                        GroupMonogram(count = members, modifier = shared)
                    } else {
                        Monogram(name = header.title, modifier = shared)
                    }
                }
            },
            titleWrapper = { title -> SharedBounds(SharedKeys.title(state.threadId)) { shared -> title(shared) } },
        )

        if (state.blocked) {
            BlockedBanner(onUnblock = actions.onUnblock)
        }
        state.summary?.let { SummaryBlock(it) }

        Box(Modifier.weight(1f)) {
            val list = entries
            if (list == null) LoadingBar(Modifier.align(Alignment.TopStart))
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
                if (showExactNotice) {
                    item(key = "exact-notice", contentType = "notice") {
                        ExactAlarmNotice(
                            onAllow = actions.onAllowExact,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                // Newest first in this reversed list: the last to go out sits at the bottom.
                items(
                    items = scheduled.asReversed(),
                    key = { "scheduled-" + it.id },
                    contentType = { "scheduled" },
                ) { message ->
                    Box(Modifier.animateItem()) {
                        ScheduledBubble(
                            message = message,
                            now = now,
                            onSendNow = { actions.onSendScheduledNow(message.id) },
                            onEditTime = { actions.onEditScheduled(message) },
                            onCancel = { actions.onCancelScheduled(message.id) },
                        )
                    }
                }
                items(
                    items = list.orEmpty(),
                    key = { it.key },
                    contentType = { if (it is ConversationEntry.Day) "day" else "bubble" },
                ) { entry ->
                    val placement = Modifier.animateItem(
                        fadeInSpec = null,
                        placementSpec = if (reduced) null else EssageMotion.standard(),
                        fadeOutSpec = if (reduced) null else EssageMotion.snappy(),
                    )
                    val isNew = initialKeys != null && entry.key !in initialKeys
                    val entrance = remember(entry.key) {
                        Animatable(if (isNew && !reduced && entered.add(entry.key)) 0f else 1f)
                    }
                    LaunchedEffect(entrance) {
                        if (entrance.value < 1f) entrance.animateTo(1f, EssageMotion.expressive())
                    }
                    Box(placement.bubbleEntrance(entry, entrance)) {
                        when (entry) {
                            is ConversationEntry.Day -> DaySeparator(entry.millis)
                            is ConversationEntry.Bubble -> MessageBubble(
                                entry = entry,
                                simMarkers = simMarkers,
                                now = now,
                                flash = entry.key == state.flashKey,
                                highlight = state.searchQuery,
                                onLongPress = { actions.onLongPressMessage(entry.message) },
                                onRetry = { actions.onRetry(entry.message) },
                                onCopyCode = actions.onCopyCode,
                                onOpenAttachment = actions.onOpenAttachment,
                                onDownload = { actions.onDownload(entry.message) },
                                onChip = actions.onChip,
                            )
                        }
                    }
                }
            }
        }

        EssageSnackbarHost(snackbar)

        Rule()
        Composer(
            draft = state.draft,
            onDraftChange = actions.onDraftChange,
            attachments = state.attachments,
            onAttach = actions.onAttach,
            onRemoveAttachment = actions.onRemoveAttachment,
            mms = state.attachments.isNotEmpty() || header.isGroup,
            sims = state.sims,
            subscriptionId = state.subscriptionId,
            onNextSim = actions.onNextSim,
            canSend = header.addresses.isNotEmpty(),
            onSend = actions.onSend,
            onSchedule = actions.onSchedule,
            replies = state.replies,
            onReply = actions.onReply,
        )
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
    /** Long-press on Send: pick a time instead of sending now. */
    onSchedule: () -> Unit,
    /** Suggested replies to the latest incoming message; hidden once the user types. */
    replies: List<String>,
    onReply: (String) -> Unit,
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
        if (replies.isNotEmpty() && draft.isEmpty() && attachments.isEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = spacing.l, end = spacing.l, top = spacing.s),
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                replies.forEach { reply ->
                    SuggestionChip(text = reply, onClick = { onReply(reply) })
                }
            }
        }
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
                // The screen plays a confirm haptic for a send instead of the generic press.
                pressHaptic = false,
                onLongClick = onSchedule,
                onLongClickLabel = "Schedule",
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

private const val FLASH_MILLIS = 2_400L

/**
 * A new bubble's entrance, driven by [progress] 0 -> 1 on a spring. Outgoing bubbles rise out of
 * the composer below them; incoming ones slide in from their own edge. Read in the draw phase.
 */
private fun Modifier.bubbleEntrance(entry: ConversationEntry, progress: Animatable<Float, AnimationVector1D>): Modifier {
    if (entry !is ConversationEntry.Bubble) return this
    val outgoing = entry.message.direction == Direction.Outgoing
    return this.graphicsLayer {
        val p = progress.value
        val remaining = 1f - p
        alpha = (0.2f + 0.8f * p).coerceIn(0f, 1f)
        if (outgoing) {
            transformOrigin = TransformOrigin(1f, 1f)
            translationY = remaining * 72.dp.toPx()
            val scale = 0.9f + 0.1f * p
            scaleX = scale
            scaleY = scale
        } else {
            translationX = -remaining * 32.dp.toPx()
        }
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
