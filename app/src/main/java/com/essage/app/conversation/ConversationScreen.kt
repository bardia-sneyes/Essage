package com.essage.app.conversation

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import com.essage.app.ui.ShowUndoNotices
import com.essage.app.ui.glideToStart
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.theme.rememberPersianText
import com.essage.app.settings.LinkPreviews as LinkPreviewsSetting
import com.essage.app.linkpreview.LocalLinkPreviews
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphIcon
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.theme.orSnap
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.ActiveConversation
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import androidx.compose.ui.res.stringResource
import com.essage.app.PendingShare
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.app.ui.EssageDialog
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Tag
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedElement
import com.essage.app.util.SharedFiles
import com.essage.app.util.SmsCounter
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
import com.essage.app.otp.CodePickSheet
import com.essage.app.util.copySensitive
import com.essage.core.otp.SenderOtpRule
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.SnackbarTone
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.data.ScheduledMessage
import com.essage.core.intelligence.ThreadSummary
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.AttachmentRules
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.OutgoingAttachment
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.Flow
import com.essage.core.intelligence.Bank
import com.essage.app.util.AppText
import com.essage.app.money.rememberMoneyState
import com.essage.app.money.rememberMoneyActions
import com.essage.app.money.MoneyNames
import com.essage.app.money.MoneyEditorSheet
import com.essage.app.money.MoneyContact
import com.essage.app.EssageApp
import com.essage.app.attachments.AttachmentSheet
import com.essage.app.attachments.AttachmentSource
import com.essage.app.attachments.ComposerFileChip
import com.essage.app.attachments.LocalAttachmentMedia
import com.essage.app.attachments.MicButton
import com.essage.app.attachments.RecordingBar
import com.essage.app.attachments.VoiceRecording
import com.essage.app.attachments.rememberAttachmentController
import com.essage.core.telephony.SimCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** The label of each payment in a bank's thread, as a chip that opens its editor. */
private fun movementChips(app: EssageApp, threadId: Long): Flow<Map<Long, ChipAction.Movement>> = app.money.state
    .map { state ->
        state.book.entries.filter { it.threadId == threadId && (it.category != null || it.account !in state.data.leftOut) }.associate { entry ->
            val label = when {
                entry.parts.isNotEmpty() -> entry.parts.joinToString(" + ") { (category, _) -> MoneyNames.category(app, category) }
                else -> entry.category?.let { MoneyNames.category(app, it) } ?: AppText.get(R.string.money_chip_label)
            }
            entry.messageId to ChipAction.Movement(label, entry.key)
        }
    }
    .catch { e ->
        Log.w("ConversationScreen", "Could not read the labels", e)
        emit(emptyMap())
    }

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
    brandHint: Brand? = null,
    /** Start with the messages the spam filters hide showing (opened from the Spam section). */
    showHidden: Boolean = false,
    /** Shown inside a notification bubble (BubbleActivity): no "Bubble" menu item. */
    inBubble: Boolean = false,
    /** Opens the recipient picker with this text and media in the composer (Forward). */
    onForward: (text: String, attachments: List<OutgoingAttachment>) -> Unit = { _, _ -> },
    /** Opens the conversation's details (people, shared media, settings); null hides the way in. */
    onOpenDetails: ((threadId: Long, title: String, members: Int, brand: Brand?) -> Unit)? = null,
    /** The settings of who a shop or card belongs to, from a payment's label editor. */
    onOpenContact: (MoneyContact) -> Unit = {},
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.essageApp
    // Set only when the view model is built: the parked share is static and does not survive
    // process death, so a "shared" route can come back with nothing in it.
    var shareLost = false
    val viewModel: ConversationViewModel = viewModel {
        val shared = if (withShared) PendingShare.take() else emptyList()
        shareLost = withShared && shared.isEmpty()
        ConversationViewModel(
            threadId = threadId,
            fallbackAddresses = addresses,
            titleHint = titleHint,
            brandHint = brandHint,
            initialShowHidden = showHidden,
            initialDraft = initialDraft,
            initialAttachments = shared,
            telephony = app.telephony,
            preferredSubscriptionId = { app.settings.current.preferredSubscriptionId },
            prefs = app.data.conversations,
            blocking = app.data.blocking,
            spam = app.data.spam,
            scheduler = app.data.scheduled,
            otpRules = app.data.otpRules,
            onThreadDeleted = app.notifier::onThreadDeleted,
            drafts = app.data.drafts,
            starred = app.data.starred,
            persistScope = app.appScope,
            savedState = createSavedStateHandle(),
            // The application's resolver: the view model outlives this activity.
            attachmentSize = { attachment -> sharedFileSize(app.contentResolver, attachment.uri) },
            movements = if (addresses.singleOrNull()?.let(Bank::of) == null) flowOf(emptyMap()) else movementChips(app, threadId),
        )
    }
    val header by viewModel.header.collectAsStateWithLifecycle()
    val entries by viewModel.entries.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val sims by viewModel.sims.collectAsStateWithLifecycle()
    val subscriptionId by viewModel.subscriptionId.collectAsStateWithLifecycle()
    // A SIM whose carrier turns MMS off can't send a voice note: the mic stays hidden and Send keeps its place.
    val mmsEnabled by produceState(initialValue = true, subscriptionId) {
        value = withContext(Dispatchers.IO) { AttachmentRules.mmsEnabled(context, subscriptionId) }
    }
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val mutedUntil by viewModel.mutedUntil.collectAsStateWithLifecycle()
    val blocked by viewModel.blocked.collectAsStateWithLifecycle()
    val isSpam by viewModel.isSpam.collectAsStateWithLifecycle()
    val stoppableAd by viewModel.stoppableAd.collectAsStateWithLifecycle()
    val scheduled by viewModel.scheduled.collectAsStateWithLifecycle()
    val replies by viewModel.replies.collectAsStateWithLifecycle()
    val summary by viewModel.summary.collectAsStateWithLifecycle()
    val starredKeys by viewModel.starredKeys.collectAsStateWithLifecycle()
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()
    val hiddenCount by viewModel.hiddenCount.collectAsStateWithLifecycle()
    val hiddenShown by viewModel.showHidden.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var canScheduleExact by remember { mutableStateOf(true) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showMute by rememberSaveable { mutableStateOf(false) }
    var showBlock by rememberSaveable { mutableStateOf(false) }
    var showStopAds by rememberSaveable { mutableStateOf(false) }
    // Schedule the draft (id null) or move an already scheduled message.
    // Saved with the picker's own state, so a rotation can't leave a stale chosen day behind.
    var scheduling by rememberSaveable(stateSaver = ScheduleTargetSaver) { mutableStateOf<ScheduleTarget?>(null) }
    val haptics = rememberEssageHaptics()
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    var pickingCode by remember { mutableStateOf<ConversationEntry.Bubble?>(null) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    // Pending MMS expiry, day separators, scheduled and mute times are judged against this.
    val now by rememberMinuteNow()

    // Gallery, camera, files, contacts, voice notes and location (see AttachmentController).
    val attach = rememberAttachmentController(
        maxPictures = ConversationViewModel.MAX_ATTACHMENTS,
        subscriptionId = { viewModel.subscriptionId.value },
        current = { viewModel.attachments },
        onAdd = viewModel::addAttachments,
        onInsertText = { text ->
            val draft = viewModel.draft.trimEnd()
            viewModel.updateDraft(if (draft.isEmpty()) text else "$draft\n$text")
        },
        onError = viewModel::showError,
        onNotice = { message -> scope.launch { snackbar.show(message) } },
        onBlocked = { message ->
            scope.launch {
                if (snackbar.show(message, actionLabel = resources.getString(R.string.media_open_settings), durationMillis = EssageSnackbarHostState.LONG_MILLIS)) {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    } catch (e: ActivityNotFoundException) {
                        Log.w("Conversation", "No settings screen", e)
                    }
                }
            }
        },
    )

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
                viewModel.showError(resources.getString(R.string.conv_no_app_for_files, kindLabel(attachment.contentType).lowercase()))
            } catch (e: IOException) {
                Log.w("Conversation", "Could not export attachment", e)
                viewModel.showError(resources.getString(R.string.conv_cant_read_attachment))
            }
        }
    }

    // Shares the text and every attachment of the selection in one go.
    fun shareSelection(text: String, media: List<Attachment>) {
        scope.launch {
            try {
                val uris = ArrayList<Uri>()
                for (a in media) uris.add(SharedFiles.export(context, a.uri.toUri(), a.contentType, a.name))
                val types = media.map { it.contentType.lowercase().substringBefore(';').trim() }.distinct()
                val type = when {
                    types.size == 1 -> types.first()
                    types.map { it.substringBefore('/') }.distinct().size == 1 -> types.first().substringBefore('/') + "/*"
                    else -> "*/*"
                }
                val send = if (uris.size == 1) {
                    Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
                } else {
                    Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
                send.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (text.isNotEmpty()) send.putExtra(Intent.EXTRA_TEXT, text)
                val clip = ClipData.newRawUri(null, uris.first())
                uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                send.clipData = clip
                context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                viewModel.showError(resources.getString(R.string.conv_no_app_for_files, kindLabel(media.first().contentType).lowercase()))
            } catch (e: IOException) {
                Log.w("Conversation", "Could not export attachments", e)
                viewModel.showError(resources.getString(R.string.conv_cant_read_attachment))
            } catch (e: SecurityException) {
                Log.w("Conversation", "Could not export attachments", e)
                viewModel.showError(resources.getString(R.string.conv_cant_read_attachment))
            }
        }
    }

    // Under the lock cover nobody sees the thread: it counts as on screen only once unlocked.
    val appLocked by app.lock.locked.collectAsStateWithLifecycle()
    val visibilityOwner = LocalActivity.current ?: remember { Any() }
    LifecycleResumeEffect(threadId, appLocked) {
        if (!appLocked) {
            ActiveConversation.show(visibilityOwner, threadId)
            viewModel.setVisible(true)
            app.notifier.cancelThread(threadId)
        }
        viewModel.refreshSims()
        canScheduleExact = viewModel.canScheduleExact()
        onPauseOrDispose {
            ActiveConversation.hide(visibilityOwner, threadId)
            viewModel.setVisible(false)
        }
    }

    // The draft is saved when the thread is left and when the app goes to the background.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.persistDraft() }
    DisposableEffect(viewModel) { onDispose { viewModel.persistDraft() } }
    BackHandler(enabled = viewModel.selection.isActive) { viewModel.clearSelection() }

    LaunchedEffect(error) {
        val message = error ?: return@LaunchedEffect
        try {
            snackbar.show(message, durationMillis = EssageSnackbarHostState.LONG_MILLIS, tone = SnackbarTone.Danger)
        } finally {
            // A newer error re-keys this effect; only clear the one that was shown.
            if (viewModel.error.value == message) viewModel.clearError()
        }
    }

    LaunchedEffect(Unit) {
        // After the process was killed the share is gone from memory, but the composer may have kept it.
        if (shareLost && viewModel.attachments.isEmpty()) snackbar.show(resources.getString(R.string.conv_shared_lost))
    }

    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        try {
            snackbar.show(message)
        } finally {
            if (viewModel.notice.value == message) viewModel.clearNotice()
        }
    }

    ShowUndoNotices(viewModel.undoNotices, snackbar)

    var labelling by rememberSaveable { mutableStateOf<String?>(null) }
    if (addresses.singleOrNull()?.let(Bank::of) != null) {
        MoneyEditorSheet(
            labelling,
            rememberMoneyState(),
            now,
            // The bank's text is the one on screen.
            rememberMoneyActions(onOpenText = {}, onOpenContact = onOpenContact),
            onDismiss = { labelling = null },
        )
    }
    val onChip: (ChipAction) -> Unit = { chip ->
        haptics.confirm()
        if (chip is ChipAction.Movement) labelling = chip.movement else when (val outcome = performChip(context, chip)) {
            is ChipOutcome.Copied -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                scope.launch { snackbar.show(resources.getString(R.string.conv_copied_text, outcome.text)) }
            }
            is ChipOutcome.NoApp -> scope.launch { snackbar.show(outcome.message) }
            ChipOutcome.Launched -> Unit
        }
    }
    val requestSchedule: () -> Unit = {
        if (viewModel.draft.isBlank() && viewModel.attachments.isEmpty()) {
            scope.launch { snackbar.show(resources.getString(R.string.conv_type_to_schedule)) }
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
    // A long thread arrives newest first, then with its history: a focus target may come later.
    LaunchedEffect(newestKey, entries?.size) {
        val list = entries ?: return@LaunchedEffect
        if (focusPending) {
            val index = list.indexOfFirst { it.key == focusKey }
            if (index >= 0) {
                focusPending = false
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

    val linkPreviewsOn = app.settings.settings.collectAsStateWithLifecycle().value.linkPreviews != LinkPreviewsSetting.Off

    // The actions are built once per view model, so that the bubbles' callbacks stay the same and
    // an unchanged bubble is skipped when something else on the screen changes. Whatever they use
    // that can change reaches them through a State that is read when they run.
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnForward by rememberUpdatedState(onForward)
    val currentOpenDetails by rememberUpdatedState(onOpenDetails)
    val currentMembersHint by rememberUpdatedState(membersHint)
    val currentResources by rememberUpdatedState(resources)
    val currentTrailingRows by rememberUpdatedState(trailingRows)
    val currentOnChip by rememberUpdatedState(onChip)
    val currentRequestSchedule by rememberUpdatedState(requestSchedule)
    val currentHandOff by rememberUpdatedState(::handOff)
    val currentShareSelection by rememberUpdatedState(::shareSelection)
    val actions = remember(viewModel, threadId, onOpenDetails != null, haptics, attach, listState, snackbar, scope, mmsEnabled) {
        ConversationActions(
            onBack = { currentOnBack() },
            onOpenMenu = { showMenu = true },
            onOpenDetails = if (onOpenDetails == null) {
                null
            } else {
                {
                    val current = viewModel.header.value
                    currentOpenDetails?.invoke(threadId, current.title, current.addresses.size.takeIf { it > 0 } ?: currentMembersHint, current.brand)
                }
            },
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
                viewModel.longPress(message)
            },
            onToggleSelect = { message ->
                haptics.tick()
                viewModel.toggleSelected(message)
            },
            selection = SelectionActions(
                onClose = viewModel::clearSelection,
                onCopy = {
                    // A code in the selection keeps the copy out of the clipboard preview, and clears it later.
                    val sensitive = selectionHasCode(viewModel.entries.value, viewModel.selection)
                    val text = ForwardText.join(viewModel.selectedMessages())
                    viewModel.clearSelection()
                    if (text.isEmpty()) {
                        scope.launch { snackbar.show(currentResources.getString(R.string.conv_nothing_to_copy)) }
                    } else {
                        if (sensitive) copySensitive(context, text, label = "message") else copyPlain(context, text)
                        haptics.confirm()
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) scope.launch { snackbar.show(currentResources.getString(R.string.conv_copied)) }
                    }
                },
                onForward = {
                    val picked = viewModel.selectedMessages()
                    viewModel.clearSelection()
                    val media = picked.flatMap { it.attachments }
                        .map { OutgoingAttachment(it.uri.toUri(), it.contentType, it.name) }
                    val kept = media.take(ConversationViewModel.MAX_ATTACHMENTS)
                    if (kept.size < media.size) {
                        // A toast, not the snackbar: this screen is left right away for the recipient picker.
                        val note = currentResources.getString(R.string.conv_forward_trimmed, kept.size, media.size)
                        Toast.makeText(context.applicationContext, note, Toast.LENGTH_LONG).show()
                    }
                    currentOnForward(ForwardText.join(picked, withSubject = true), kept)
                },
                onShare = {
                    val picked = viewModel.selectedMessages()
                    viewModel.clearSelection()
                    val text = ForwardText.join(picked)
                    val media = picked.flatMap { it.attachments }
                    when {
                        media.isNotEmpty() -> currentShareSelection(text, media)
                        text.isNotEmpty() -> shareText(context, text)
                    }
                },
                onStar = viewModel::toggleStarSelected,
                onDelete = { confirmDelete = true },
                onDetails = {
                    val message = viewModel.selectedMessages().singleOrNull()
                    viewModel.clearSelection()
                    if (message != null) viewModel.showDetails(message)
                },
                onReply = {
                    val message = viewModel.selectedMessages().singleOrNull()
                    viewModel.clearSelection()
                    if (message != null) viewModel.replyTo(message)
                },
            ),
            onReplyTo = { message ->
                haptics.confirm()
                viewModel.replyTo(message)
            },
            onCancelReply = viewModel::cancelReply,
            onToggleHidden = viewModel::toggleHidden,
            onReload = viewModel::reloadThread,
            onJumpTo = { key ->
                val list = viewModel.entries.value.orEmpty()
                val index = list.indexOfFirst { it.key == key }
                if (index >= 0) {
                    scope.launch {
                        listState.animateScrollToItem((index + currentTrailingRows - 2).coerceAtLeast(0))
                        flashKey = key
                    }
                } else {
                    scope.launch { snackbar.show(currentResources.getString(R.string.conv_message_gone)) }
                }
            },
            onRetry = { message -> haptics.tick(); viewModel.retry(message) },
            onCancelSending = viewModel::cancelSending,
            onWrongCode = { entry -> pickingCode = entry },
            onCopyCode = { code ->
                copySensitive(context, code)
                haptics.confirm()
                // Android 13+ confirms copies itself; older versions get ours.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    scope.launch { snackbar.show(currentResources.getString(R.string.conv_code_copied, code)) }
                }
            },
            onOpenAttachment = { attachment ->
                when {
                    attachment.isImage -> viewing = attachment
                    // Only types a viewer is safe to be handed are opened; the rest go to Share.
                    SharedFiles.canOpenExternally(attachment.contentType) -> currentHandOff(attachment, false)
                    else -> currentHandOff(attachment, true)
                }
            },
            onDownload = viewModel::download,
            onChip = { chip -> currentOnChip(chip) },
            onDraftChange = viewModel::updateDraft,
            onAttach = { attach.sheetOpen = true },
            onRemoveAttachment = viewModel::removeAttachment,
            onChooseSim = viewModel::chooseSim,
            onSend = {
                haptics.confirm()
                viewModel.send()
                // The new message lands at the bottom: follow it even from far up the history.
                scope.launch { listState.scrollToItem(0) }
                // Sending is the other moment the conversation shortcut is refreshed.
                val sentTo = viewModel.header.value
                app.appScope.launch {
                    app.notifier.publishConversation(threadId, sentTo.title, sentTo.addresses.singleOrNull(), sentTo.brand)
                }
            },
            onSchedule = { currentRequestSchedule() },
            onReply = viewModel::useReply,
            onPickAttachment = attach::pick,
            onDismissAttach = { attach.sheetOpen = false },
            onVoiceStart = if (mmsEnabled) {
                { attach.startVoice() }
            } else {
                null
            },
            onVoiceFinish = attach::finishVoice,
            onVoiceCancel = attach::cancelVoice,
        )
    }
    // Typing, picking files and quoting are read inside the composer only (see [ComposerInputs]).
    val composer = remember(viewModel) {
        ComposerInputs(draft = { viewModel.draft }, attachments = { viewModel.attachments }, replyTo = { viewModel.replyTo })
    }
    CompositionLocalProvider(LocalAttachmentMedia provides attach.media, LocalLinkPreviews provides app.linkPreviews) {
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
                draft = "",
                attachments = emptyList(),
                canScheduleExact = canScheduleExact,
                now = now,
                searchQuery = searchQuery,
                flashKey = flashKey,
                selection = viewModel.selection,
                starredKeys = starredKeys,
                attachSheetOpen = attach.sheetOpen,
                recording = attach.recording,
                composer = composer,
                linkPreviews = linkPreviewsOn && isSpam == false,
                hiddenCount = hiddenCount,
                showHidden = hiddenShown,
                loadFailed = loadFailed,
            ),
            listState = listState,
            snackbar = snackbar,
            actions = actions,
        )
    }

    if (showMenu) {
        ConversationMenu(
            onDetails = onOpenDetails?.let { open ->
                {
                    showMenu = false
                    open(threadId, header.title, header.addresses.size.takeIf { it > 0 } ?: membersHint, header.brand)
                }
            },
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
            isSpam = isSpam == true,
            onSpam = {
                showMenu = false
                viewModel.toggleSpam()
            },
            onStopAds = if (stoppableAd == null) {
                null
            } else {
                {
                    showMenu = false
                    showStopAds = true
                }
            },
            onNotifications = {
                showMenu = false
                openSystemSettings(context) {
                    app.notifier.conversations.notificationSettingsIntent(threadId, header.title, header.addresses.singleOrNull(), header.brand)
                }
            },
            onBubble = if (inBubble) {
                null
            } else {
                {
                    showMenu = false
                    openSystemSettings(context) {
                        app.notifier.conversations.bubbleSettingsIntent(threadId, header.title, header.addresses.singleOrNull(), header.brand)
                    }
                }
            },
        )
    }

    stoppableAd?.takeIf { showStopAds }?.let { ad ->
        StopAdsDialog(
            address = ad.address,
            onReply = {
                showStopAds = false
                viewModel.stopAds(ad)
            },
            onOperator = {
                showStopAds = false
                dialOperatorAdsCode(context)
            },
            onDismiss = { showStopAds = false },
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
            title = stringResource(if (target.id == null) R.string.conv_schedule_message else R.string.conv_move_scheduled),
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

    // The sheets keep showing what they showed while they slide away.
    val lastPicking = remember { mutableStateOf<ConversationEntry.Bubble?>(null) }
    pickingCode?.let { lastPicking.value = it }
    lastPicking.value?.let { entry ->
        CodePickSheet(
            visible = pickingCode != null,
            body = entry.message.body,
            currentCode = entry.code?.code,
            onPick = { index, number ->
                viewModel.setCodeRule(entry.message.address, SenderOtpRule.Pick(index, number.code.length))
                copySensitive(context, number.code)
                haptics.confirm()
                pickingCode = null
            },
            onNoCode = {
                viewModel.setCodeRule(entry.message.address, SenderOtpRule.Never)
                pickingCode = null
            },
            onDismiss = { pickingCode = null },
        )
    }

    if (confirmDelete) {
        DeleteMessagesDialog(
            count = viewModel.selection.count,
            onConfirm = {
                confirmDelete = false
                haptics.confirm()
                viewModel.deleteSelected()
            },
            onDismiss = { confirmDelete = false },
        )
    }

    val details = viewModel.details
    val lastDetails = remember { mutableStateOf(details) }
    if (details != null) lastDetails.value = details
    lastDetails.value?.let { (message, extra) ->
        val rows = remember(message, extra, header, sims) {
            MessageDetailRows.build(
                message = message,
                details = extra,
                label = ConversationViewModel.senderLabels(header.recipients),
                threadAddresses = header.addresses,
                sims = sims,
                labels = DetailLabels.localized(),
            )
        }
        MessageDetailsSheet(
            visible = details != null,
            rows = rows,
            preview = message.body.ifEmpty { null },
            loading = extra == null,
            onDismiss = viewModel::hideDetails,
        )
    }
}

/** Hands plain text to the system share sheet. */
private fun shareText(context: android.content.Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
    try {
        context.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Log.w("Conversation", "No app to share with", e)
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
    /** The composer's text, used when [composer] is null (a preview or a test). */
    val draft: String,
    /** The picked files, used when [composer] is null. */
    val attachments: List<OutgoingAttachment>,
    val canScheduleExact: Boolean,
    /** Pending MMS expiry and scheduled times are judged against this. */
    val now: Long,
    /** Text to highlight inside the bubbles. */
    val searchQuery: String?,
    /** The message briefly outlined in the accent (a search hit). */
    val flashKey: String?,
    /** Messages picked by a long-press; empty when not selecting. */
    val selection: MessageSelection = MessageSelection.None,
    /** Keys of starred messages, for the star by their time. */
    val starredKeys: Set<String> = emptySet(),
    /** The attachment sheet over the composer. */
    val attachSheetOpen: Boolean = false,
    /** A voice note being recorded: the composer shows its time and level. */
    val recording: VoiceRecording? = null,
    /** The message the next send replies to, shown over the composer; used when [composer] is null. */
    val replyTo: ReplyTarget? = null,
    /** Where the composer reads its text, files and reply target, so typing redraws only the composer. */
    val composer: ComposerInputs? = null,
    /** Cards under links (the setting is on and the thread isn't spam). */
    val linkPreviews: Boolean = false,
    /** Messages "Hide each message" took out of the list; a note under the header says so. */
    val hiddenCount: Int = 0,
    /** The hidden messages are shown after all. */
    val showHidden: Boolean = false,
    /** The thread could not be read: a retry replaces the empty list. */
    val loadFailed: Boolean = false,
)

/**
 * The composer's text, picked files and reply target, as functions the composer calls while it is
 * drawn. Read there, a keystroke redraws the composer alone; passed down as values they would be
 * read by the screen, which would then rebuild every bubble on each letter.
 */
@Stable
internal class ComposerInputs(
    val draft: () -> String,
    val attachments: () -> List<OutgoingAttachment>,
    val replyTo: () -> ReplyTarget?,
)

/** What the conversation screen's controls do; wired to the view model by [ConversationScreen]. */
internal class ConversationActions(
    val onBack: () -> Unit,
    val onOpenMenu: () -> Unit,
    val onOpenDetails: (() -> Unit)? = null,
    val onUnblock: () -> Unit,
    val onAllowExact: () -> Unit,
    val onSendScheduledNow: (Long) -> Unit,
    val onEditScheduled: (ScheduledMessage) -> Unit,
    val onCancelScheduled: (Long) -> Unit,
    val onLongPressMessage: (Message) -> Unit,
    val onRetry: (Message) -> Unit,
    val onCopyCode: (String) -> Unit,
    /** "Cancel sending" under a message still waiting or sending. */
    val onCancelSending: (Message) -> Unit = {},
    /** "Not the code?" under a message's code chip. */
    val onWrongCode: (ConversationEntry.Bubble) -> Unit = {},
    val onOpenAttachment: (Attachment) -> Unit,
    val onDownload: (Message) -> Unit,
    val onChip: (ChipAction) -> Unit,
    val onDraftChange: (String) -> Unit,
    val onAttach: () -> Unit,
    val onRemoveAttachment: (OutgoingAttachment) -> Unit,
    /** Send the next message from this SIM (picked in the composer's SIM menu). */
    val onChooseSim: (Int) -> Unit,
    val onSend: () -> Unit,
    val onSchedule: () -> Unit,
    val onReply: (String) -> Unit,
    /** A tap on a bubble while selecting. */
    val onToggleSelect: (Message) -> Unit = {},
    /** The selection bar's buttons; null keeps the normal header. */
    val selection: SelectionActions? = null,
    val onPickAttachment: (AttachmentSource) -> Unit = {},
    val onDismissAttach: () -> Unit = {},
    /** Hold on the mic; null hides the mic (Send stays). */
    val onVoiceStart: (() -> Unit)? = null,
    val onVoiceFinish: () -> Unit = {},
    val onVoiceCancel: () -> Unit = {},
    /** Reply to this message (a swipe on its bubble); null turns the gesture off. */
    val onReplyTo: ((Message) -> Unit)? = null,
    val onCancelReply: () -> Unit = {},
    /** Scroll to the message with this key and flash it (a tapped quote). */
    val onJumpTo: (String) -> Unit = {},
    /** Show or hide again the messages hidden by the spam filters. */
    val onToggleHidden: () -> Unit = {},
    /** Read the thread again after it failed to load. */
    val onReload: () -> Unit = {},
)

/** When the row happened: a message's time, or the day separator's. */
private fun ConversationEntry.timeMillis(): Long = when (this) {
    is ConversationEntry.Day -> millis
    is ConversationEntry.Bubble -> message.dateMillis
}

/**
 * The message list fills the screen and scrolls under a frosted header (with the blocked banner
 * and summary) and a floating composer, both glass over it. Stateless apart from entrances.
 */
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
    val spacing = EssageTheme.spacing
    val density = LocalDensity.current
    val simName = rememberSimName()
    val simMarkers = remember(state.sims, simName) { SimChoice.markers(state.sims, simName) }
    val showExactNotice = scheduled.isNotEmpty() && !state.canScheduleExact
    // Keys on screen when the thread first loaded; anything newer gets an entrance.
    val initialKeys = remember(entries == null) { entries?.mapTo(HashSet()) { it.key } }
    // Older history that pages in later is not new either: only entries after the newest one seen then are.
    val initialNewest = remember(entries == null) { entries?.let { list -> list.maxOfOrNull { it.timeMillis() } ?: Long.MIN_VALUE } }
    val entered = remember { HashSet<String>() }
    // A scheduled message that joins or comes back goes under the newest one, where the list would not
    // show it: it keeps what was at the bottom in place. At the bottom already, follow it down.
    var waiting by remember { mutableIntStateOf(scheduled.size) }
    LaunchedEffect(scheduled.size) {
        val joined = scheduled.size - waiting
        waiting = scheduled.size
        if (joined <= 0) return@LaunchedEffect
        withFrameNanos { }
        if (listState.firstVisibleItemIndex <= joined) listState.glideToStart(reduced)
    }
    val backdrop = rememberBackdrop()
    var topHeight by remember { mutableIntStateOf(0) }
    var bottomHeight by remember { mutableIntStateOf(0) }

    Box(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .backdropSource(backdrop),
        ) {
            AuroraBackground(
                Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                intensity = 0.55f,
            )
            val list = entries
            if (list == null && !state.loadFailed) {
                LoadingBar(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(top = with(density) { topHeight.toDp() }),
                )
            }
            if (state.loadFailed && list.isNullOrEmpty()) {
                EmptyState(
                    title = stringResource(R.string.conv_load_failed),
                    detail = stringResource(R.string.conv_load_failed_detail),
                    glyph = GlyphType.Sparkle,
                    action = {
                        EssageButton(
                            text = stringResource(R.string.conv_load_retry),
                            onClick = actions.onReload,
                            style = EssageButtonStyle.Accent,
                        )
                    },
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (list != null && list.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.conv_say_hello),
                    detail = if (header.title.isEmpty()) {
                        stringResource(R.string.conv_empty_unnamed)
                    } else {
                        stringResource(R.string.conv_empty_named, header.title)
                    },
                    glyph = GlyphType.Sparkle,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.fillMaxSize(),
                // The bars' heights are read when the list measures, not here: the composer opening a
                // row or the keyboard rising re-lays the list out without recomposing this screen.
                contentPadding = remember(density, spacing) {
                    BarPadding(density, spacing.gutter, spacing.s, top = { topHeight }, bottom = { bottomHeight })
                },
            ) {
                if (showExactNotice) {
                    item(key = "exact-notice", contentType = "notice") {
                        ExactAlarmNotice(
                            onAllow = actions.onAllowExact,
                            modifier = Modifier.essageItem(this, reduced),
                        )
                    }
                }
                // Newest first in this reversed list: the last to go out sits at the bottom.
                items(
                    items = scheduled.asReversed(),
                    key = { "scheduled-" + it.id },
                    contentType = { "scheduled" },
                ) { message ->
                    Box(Modifier.essageItem(this, reduced)) {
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
                    val isNew = initialKeys != null && entry.key !in initialKeys &&
                        initialNewest != null && entry.timeMillis() > initialNewest
                    val entrance = remember(entry.key) {
                        Animatable(if (isNew && !reduced && entered.add(entry.key)) 0f else 1f)
                    }
                    LaunchedEffect(entrance) {
                        if (entrance.value < 1f) entrance.animateTo(1f, EssageMotion.expressive())
                    }
                    Box(placement.bubbleEntrance(entry, entrance, rtl = LocalLayoutDirection.current == LayoutDirection.Rtl)) {
                        when (entry) {
                            is ConversationEntry.Day -> DaySeparator(entry.millis, now)
                            is ConversationEntry.Bubble -> MessageBubble(
                                entry = entry,
                                simMarkers = simMarkers,
                                now = now,
                                flash = entry.key == state.flashKey,
                                highlight = state.searchQuery,
                                onLongPress = { actions.onLongPressMessage(entry.message) },
                                onRetry = { actions.onRetry(entry.message) },
                                onCancelSending = { actions.onCancelSending(entry.message) },
                                onCopyCode = actions.onCopyCode,
                                onWrongCode = { actions.onWrongCode(entry) },
                                onOpenAttachment = actions.onOpenAttachment,
                                onDownload = { actions.onDownload(entry.message) },
                                onChip = actions.onChip,
                                selectionMode = state.selection.isActive,
                                selected = entry.key in state.selection,
                                onToggleSelect = { actions.onToggleSelect(entry.message) },
                                starred = entry.key in state.starredKeys,
                                onQuoteClick = actions.onJumpTo,
                                onSwipeReply = actions.onReplyTo?.let { reply -> { reply(entry.message) } },
                                linkPreview = state.linkPreviews,
                            )
                        }
                    }
                }
            }
        }

        Column(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { topHeight = it.height },
        ) {
            val members = if (header.addresses.isNotEmpty()) header.addresses.size else state.membersHint
            val muted = stringResource(R.string.conv_muted)
            val mutedUntil = stringResource(R.string.conv_muted_until)
            val muteLabel = remember(state.mutedUntil, state.now, muted, mutedUntil) {
                MuteDuration.describe(state.mutedUntil, state.now, muted = muted, mutedUntil = { mutedUntil.format(it) })
            }
            val baseSubtitle = header.subtitle.takeIf { it.isNotEmpty() && it != header.title }
            val lineColor = EssageTheme.colors.lineSubtle
            GlassSurface(
                shape = RectangleShape,
                backdrop = backdrop,
                border = false,
                modifier = Modifier.drawBehind {
                    drawLine(lineColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                },
            ) {
                val selectionActions = actions.selection
                val selecting = state.selection.isActive && selectionActions != null
                val headerSwap by animateFloatAsState(
                    targetValue = if (selecting) 1f else 0f,
                    animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
                    label = "headerSwap",
                )
                Box {
                    BackTopBar(
                        title = header.title.ifEmpty { stringResource(R.string.conv_conversation) },
                        subtitle = listOfNotNull(baseSubtitle, muteLabel).joinToString(" · ").ifEmpty { null },
                        onBack = actions.onBack,
                        onTitleClick = actions.onOpenDetails,
                        titleClickLabel = stringResource(R.string.conv_details),
                        background = Color.Transparent,
                        actions = {
                            GlyphButton(type = GlyphType.More, label = stringResource(R.string.conv_options), onClick = actions.onOpenMenu)
                        },
                        leading = {
                            SharedElement(SharedKeys.monogram(state.threadId)) { shared ->
                                if (members > 1) {
                                    GroupMonogram(count = members, size = 40.dp, modifier = shared)
                                } else {
                                    SenderAvatar(name = header.title, brand = header.brand, size = 40.dp, modifier = shared)
                                }
                            }
                        },
                        titleWrapper = { title -> SharedBounds(SharedKeys.title(state.threadId)) { shared -> title(shared) } },
                        // Kept in place under the selection bar so the header keeps its height.
                        modifier = Modifier
                            .graphicsLayer { alpha = 1f - headerSwap }
                            .then(if (selecting) Modifier.clearAndSetSemantics {} else Modifier),
                    )
                    if (selectionActions != null) {
                        SelectionBarOverlay(
                            selection = state.selection,
                            starredKeys = state.starredKeys,
                            actions = selectionActions,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }
            }
            if (state.blocked) {
                BlockedBanner(onUnblock = actions.onUnblock)
            }
            if (state.hiddenCount > 0) {
                HiddenNote(count = state.hiddenCount, shown = state.showHidden, onToggle = actions.onToggleHidden)
            }
            state.summary?.let { SummaryBlock(it) }
        }

        JumpToLatest(
            listState = listState,
            entries = entries,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                // Rides just above the composer; its height is read when placing, not composing.
                .offset { IntOffset(0, -bottomHeight) }
                .padding(bottom = spacing.s),
        )

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomHeight = it.height },
        ) {
            EssageSnackbarHost(snackbar, Modifier.padding(horizontal = spacing.gutter, vertical = spacing.s))
            ComposerHost(state = state, header = header, actions = actions, backdrop = backdrop)
        }

        AttachmentSheet(
            visible = state.attachSheetOpen,
            backdrop = backdrop,
            onPick = actions.onPickAttachment,
            onDismiss = actions.onDismissAttach,
        )
    }
}

/**
 * A pill over the bottom of the thread once the newest messages have scrolled out of view. It
 * counts texts that came in since, lighting up in the brand fill when there are any, and a tap
 * glides back to the newest message.
 */
@Composable
private fun JumpToLatest(listState: LazyListState, entries: List<ConversationEntry>?, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val scope = rememberCoroutineScope()
    val haptics = rememberEssageHaptics()
    val away by remember { derivedStateOf { listState.firstVisibleItemIndex > 2 } }
    val latest by rememberUpdatedState(entries)
    // The newest message when the reader scrolled away: incoming texts newer than it are unseen.
    var anchor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(away) { anchor = if (away) latest?.firstOrNull { it is ConversationEntry.Bubble }?.key else null }
    val unseen = remember(entries, anchor) {
        val at = entries?.indexOfFirst { it.key == anchor } ?: -1
        if (anchor == null || entries == null || at <= 0) {
            0
        } else {
            entries.subList(0, at).count { it is ConversationEntry.Bubble && it.message.direction == Direction.Incoming }
        }
    }
    AnimatedVisibility(
        visible = away,
        modifier = modifier,
        enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.6f),
        exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.6f),
    ) {
        val label = stringResource(R.string.conv_jump_latest)
        val count = if (unseen > 0) pluralStringResource(R.plurals.conv_new_below, unseen, unseen) else null
        val lit by animateFloatAsState(
            targetValue = if (unseen > 0) 1f else 0f,
            animationSpec = EssageMotion.standard<Float>().orSnap(reduced),
            label = "jumpLit",
        )
        val pill = EssageTheme.shapes.pill
        val ink = lerp(colors.content, colors.onAccent, lit)
        Row(
            Modifier
                .clip(pill)
                .clickable(role = Role.Button, onClickLabel = label) {
                    haptics.tick()
                    scope.launch { listState.glideToStart(reduced) }
                }
                .semantics(mergeDescendants = true) { contentDescription = if (count != null) "$count. $label" else label }
                .glass(pill, colors)
                .drawBehind { drawRoundRect(colors.brand, alpha = lit, cornerRadius = CornerRadius(size.height / 2)) }
                .heightIn(min = 40.dp)
                .padding(horizontal = spacing.m, vertical = spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        ) {
            Glyph(GlyphType.ChevronDown, size = 18.dp, color = ink)
            AnimatedVisibility(
                visible = count != null,
                enter = expandHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced)) + fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)),
                exit = shrinkHorizontally(EssageMotion.snappy<IntSize>().orSnap(reduced)) + fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)),
            ) {
                // Keeps the last count while it folds away.
                var shown by remember { mutableStateOf(count.orEmpty()) }
                if (count != null) shown = count
                Text(shown, style = EssageTheme.typography.label, color = ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun DaySeparator(millis: Long, now: Long) {
    val spacing = EssageTheme.spacing
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = spacing.m),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = TimeFormat.dayLabel(millis, now),
            style = EssageTheme.typography.caption.copy(
                fontFamily = EssageTheme.typography.fonts.semiBold,
                fontWeight = FontWeight.SemiBold,
            ),
            color = EssageTheme.colors.contentMuted,
            modifier = Modifier
                .glass(EssageTheme.shapes.pill, EssageTheme.colors)
                .padding(horizontal = spacing.m, vertical = spacing.xs + spacing.xxs),
        )
    }
}

/**
 * Reads the composer's inputs and draws it. It is a function of its own so that the reads happen
 * here, in a scope that only this composer redraws.
 */
@Composable
private fun ComposerHost(state: ConversationViewState, header: ConversationHeader, actions: ConversationActions, backdrop: Backdrop) {
    val inputs = state.composer
    val draft = inputs?.draft?.invoke() ?: state.draft
    val attachments = inputs?.attachments?.invoke() ?: state.attachments
    val replyTo = if (inputs != null) inputs.replyTo() else state.replyTo
    Composer(
        draft = draft,
        onDraftChange = actions.onDraftChange,
        attachments = attachments,
        onAttach = actions.onAttach,
        onRemoveAttachment = actions.onRemoveAttachment,
        mms = attachments.isNotEmpty() || header.isGroup,
        sims = state.sims,
        subscriptionId = state.subscriptionId,
        onChooseSim = actions.onChooseSim,
        canSend = header.addresses.isNotEmpty(),
        onSend = actions.onSend,
        onSchedule = actions.onSchedule,
        replies = state.replies,
        onReply = actions.onReply,
        replyTo = replyTo,
        onCancelReply = actions.onCancelReply,
        backdrop = backdrop,
        recording = state.recording,
        onVoiceStart = actions.onVoiceStart,
        onVoiceFinish = actions.onVoiceFinish,
        onVoiceCancel = actions.onVoiceCancel,
    )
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
    onChooseSim: (Int) -> Unit,
    canSend: Boolean,
    onSend: () -> Unit,
    /** Long-press on Send: pick a time instead of sending now. */
    onSchedule: () -> Unit,
    /** Suggested replies to the latest incoming message; hidden once the user types. */
    replies: List<String>,
    onReply: (String) -> Unit,
    backdrop: Backdrop,
    replyTo: ReplyTarget? = null,
    onCancelReply: () -> Unit = {},
    recording: VoiceRecording? = null,
    /** Hold on the mic; null keeps Send in its place. */
    onVoiceStart: (() -> Unit)? = null,
    onVoiceFinish: () -> Unit = {},
    onVoiceCancel: () -> Unit = {},
) {
    var slide by remember { mutableFloatStateOf(0f) }
    val focus = remember { FocusRequester() }
    // Picking a message to reply to puts the cursor in the composer.
    LaunchedEffect(replyTo?.key) {
        if (replyTo != null) {
            try {
                focus.requestFocus()
            } catch (e: IllegalStateException) {
                // The field isn't laid out (a voice note is recording); nothing to focus.
            }
        }
    }
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    // Send puts the quote line in front of a reply, which can switch the text to UCS-2 or add segments.
    val counted = remember(draft, replyTo?.snippet) {
        if (replyTo != null && draft.isNotBlank()) Quotes.compose(replyTo.snippet, draft.trim()) else draft
    }
    val count = remember(counted) { SmsCounter.count(counted) }
    val fade = colors.background
    Column(
        Modifier
            .fillMaxWidth()
            // Content dissolves into the canvas under the floating composer.
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to fade.copy(alpha = 0f),
                        0.22f to fade.copy(alpha = 0.86f),
                        1f to fade.copy(alpha = 0.98f),
                    ),
                )
            }
            .navigationBarsPadding()
            .imePadding(),
    ) {
        val reduced = EssageTheme.reducedMotion
        // Rows above the field open and fold on a spring rather than jumping the thread by their height.
        val rowEnter = expandVertically(EssageMotion.standard<IntSize>().orSnap(reduced)) + fadeIn(EssageMotion.snappy<Float>().orSnap(reduced))
        val rowExit = shrinkVertically(EssageMotion.snappy<IntSize>().orSnap(reduced)) + fadeOut(EssageMotion.snappy<Float>().orSnap(reduced))
        AnimatedVisibility(visible = replyTo != null, enter = rowEnter, exit = rowExit) {
            // Keeps showing the last target while it slides away.
            var shown by remember { mutableStateOf(replyTo) }
            if (replyTo != null) shown = replyTo
            shown?.let { target ->
                ReplyPreview(
                    target = target,
                    onCancel = onCancelReply,
                    modifier = Modifier.padding(start = spacing.gutter, end = spacing.gutter, top = spacing.m),
                )
            }
        }
        AnimatedVisibility(
            visible = replyTo == null && replies.isNotEmpty() && draft.isEmpty() && attachments.isEmpty(),
            enter = rowEnter,
            exit = rowExit,
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.m),
                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
            ) {
                replies.forEachIndexed { index, reply ->
                    SuggestionChip(text = reply, index = index, onClick = { onReply(reply) })
                }
            }
        }
        AnimatedVisibility(visible = attachments.isNotEmpty(), enter = rowEnter, exit = rowExit) {
            // Keeps showing the last picks while the row folds away.
            var shown by remember { mutableStateOf(attachments) }
            if (attachments.isNotEmpty()) shown = attachments
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.m),
                horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
            ) {
                shown.forEach { attachment ->
                    val visual = attachment.contentType.startsWith("image/") || attachment.contentType.startsWith("video/")
                    if (visual) {
                        ComposerAttachment(
                            model = attachment.uri,
                            isVideo = attachment.contentType.startsWith("video/"),
                            onRemove = { onRemoveAttachment(attachment) },
                        )
                    } else {
                        ComposerFileChip(attachment = attachment, onRemove = { onRemoveAttachment(attachment) })
                    }
                }
            }
        }
        AnimatedVisibility(visible = sims.size > 1 && recording == null, enter = rowEnter, exit = rowExit) {
            // The SIM rides above the field as a chip of its own, lined up with the field's text,
            // rather than inside the field's glass where it doubled the box.
            val sim = sims.firstOrNull { it.subscriptionId == subscriptionId } ?: sims.firstOrNull()
            if (sim != null) SimChip(
                sim = sim,
                sims = sims,
                onChoose = onChooseSim,
                modifier = Modifier.padding(start = spacing.gutter + ComposerSideButton + spacing.s, top = spacing.s),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.s + spacing.xxs, bottom = spacing.m),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            GlyphButton(
                type = GlyphType.Plus,
                label = stringResource(R.string.conv_attach),
                onClick = onAttach,
                modifier = Modifier.padding(bottom = 2.dp),
            )
            GlassSurface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                backdrop = backdrop,
            ) {
                Column {
                    if (recording != null) {
                        RecordingBar(recording = recording, slide = slide, onCancel = onVoiceCancel)
                    } else {
                        EssageTextField(
                            value = draft,
                            onValueChange = onDraftChange,
                            placeholder = stringResource(if (mms) R.string.conv_mms_placeholder else R.string.conv_message_placeholder),
                            singleLine = false,
                            framed = false,
                            shape = RoundedCornerShape(24.dp),
                            contentPadding = PaddingValues(horizontal = spacing.l, vertical = 11.dp),
                            modifier = Modifier
                                .focusRequester(focus)
                                .fillMaxWidth()
                                .heightIn(max = 160.dp),
                        )
                    }
                    // Only worth showing once the text is long enough to split.
                    AnimatedVisibility(visible = !mms && (counted.length > 100 || count.segments > 1), enter = rowEnter, exit = rowExit) {
                        Text(
                            text = stringResource(
                                if (count.unicode) R.string.conv_sms_counter_unicode else R.string.conv_sms_counter,
                                count.remaining,
                                count.segments,
                            ),
                            style = EssageTheme.typography.caption,
                            color = colors.contentMuted,
                            modifier = Modifier.padding(start = spacing.l, bottom = spacing.s),
                        )
                    }
                }
            }
            // Nothing typed or attached: the mic takes Send's place (hold to record a voice note). The
            // two read as one disc: the mic fades as the first letter lands, and Send, appearing in its
            // place, lights up and lifts its arrow.
            val micMode = onVoiceStart != null && canSend && (recording != null || (draft.isBlank() && attachments.isEmpty()))
            // A short fade between the two, each faded draw by draw (no offscreen layer), so Send's glow
            // isn't cut square as it fades in. The one being shown sits on top and takes touches.
            val micShown by animateFloatAsState(
                targetValue = if (micMode) 1f else 0f,
                animationSpec = tween<Float>(MIC_SEND_FADE_MILLIS).orSnap(reduced),
                label = "micOrSend",
            )
            Box(Modifier.padding(bottom = 2.dp), contentAlignment = Alignment.Center) {
                if (micShown < 1f) {
                    SendButton(
                        ready = canSend && (draft.isNotBlank() || attachments.isNotEmpty()),
                        onSend = onSend,
                        onSchedule = onSchedule,
                        modifier = Modifier.graphicsLayer {
                            alpha = 1f - micShown
                            compositingStrategy = CompositingStrategy.ModulateAlpha
                        },
                    )
                }
                if (micShown > 0f && onVoiceStart != null) {
                    MicButton(
                        recording = recording,
                        onStart = onVoiceStart,
                        onRelease = onVoiceFinish,
                        onCancel = onVoiceCancel,
                        onSlide = { slide = it },
                        modifier = Modifier
                            .zIndex(if (micMode) 1f else 0f)
                            .graphicsLayer {
                                alpha = micShown
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            },
                    )
                }
            }
        }
    }
}

/**
 * The list's padding under the floating top bar and composer: [top] and [bottom] (pixels) are
 * state read when the list measures, so a change re-lays it out instead of recomposing.
 */
@Stable
private class BarPadding(
    private val density: Density,
    private val side: Dp,
    private val gap: Dp,
    private val top: () -> Int,
    private val bottom: () -> Int,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = side
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = side
    override fun calculateTopPadding(): Dp = with(density) { top().toDp() } + gap
    override fun calculateBottomPadding(): Dp = with(density) { bottom().toDp() } + gap
}

private const val MIC_SEND_FADE_MILLIS = 110

/** The attach button beside the field, and Send / mic on the other side. */
private val ComposerSideButton = 44.dp

/**
 * Send: a quiet glass disc while there is nothing to send, morphing on a spring into a glowing
 * brand-gradient disc with the arrow rising into place as soon as there is. Long-press schedules.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SendButton(ready: Boolean, onSend: () -> Unit, onSchedule: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Starts dark even when it appears ready (taking the mic's place as the first letter is typed),
    // so it always lights up on screen.
    val lightUp = remember { Animatable(if (reduced) (if (ready) 1f else 0f) else 0f) }
    LaunchedEffect(ready) { lightUp.animateTo(if (ready) 1f else 0f, EssageMotion.bouncy<Float>().orSnap(reduced)) }
    val morph = lightUp.value
    // On send the arrow flies up, toward the bubble it just made.
    val flick = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val press by animateFloatAsState(
        targetValue = if (pressed && ready) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "sendPress",
    )
    val sendLabel = stringResource(R.string.conv_send)
    val scheduleLabel = stringResource(R.string.conv_schedule)
    val brand = colors.brand
    val m = morph.coerceIn(0f, 1f)
    // At rest the arrow lies along the reading direction, then rises as the button lights up.
    val restAngle = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -90f else 90f
    Box(
        modifier
            // The click area is outermost and at least the 48dp touch minimum, as on the attach button.
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                enabled = ready,
                role = Role.Button,
                onClickLabel = sendLabel,
                onLongClickLabel = scheduleLabel,
                onLongClick = {
                    haptics.longPress()
                    onSchedule()
                },
                // The screen plays a confirm haptic for a send instead of the generic press.
                onClick = {
                    onSend()
                    if (!reduced) {
                        scope.launch {
                            flick.snapTo(0f)
                            flick.animateTo(1f, EssageMotion.crossfade())
                            flick.snapTo(0f)
                        }
                    }
                },
            )
            .semantics { contentDescription = sendLabel }
            .minimumInteractiveComponentSize()
            .size(ComposerSideButton)
            .graphicsLayer {
                val s = (0.92f + 0.08f * morph) * (1f - (1f - EssageMotion.ICON_PRESS_SCALE) * press)
                scaleX = s
                scaleY = s
            }
            .glow(CircleShape, 16.dp, brush = brand, offsetY = 5.dp, alpha = 0.3f * m)
            .glass(CircleShape, colors)
            .drawBehind { drawCircle(brand, alpha = m) }
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(
            type = GlyphType.Send,
            size = 22.dp,
            color = lerp(colors.contentMuted, colors.onAccent, m),
            modifier = Modifier.graphicsLayer {
                rotationZ = (1f - morph) * restAngle
                translationY = (1f - m) * 1.dp.toPx() - flick.value * 18.dp.toPx()
                alpha = 1f - flick.value
            },
        )
    }
}

/**
 * The SIM the next message leaves from, as a small pill. A tap only opens a menu of the SIMs; the
 * switch happens when one is picked there, so a stray touch near the text field changes nothing.
 */
@Composable
private fun SimChip(sim: SimCard, sims: List<SimCard>, onChoose: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val haptics = rememberEssageHaptics()
    val switchLabel = stringResource(R.string.conv_sim_switch, sim.label)
    val simName = rememberSimName()
    var picking by remember { mutableStateOf(false) }
    Row(
        modifier
            .minimumInteractiveComponentSize()
            .clip(EssageTheme.shapes.pill)
            .background(colors.content.copy(alpha = 0.07f))
            .clickable(role = Role.Button, onClickLabel = switchLabel) { picking = true }
            .semantics { contentDescription = switchLabel }
            .padding(start = spacing.s + spacing.xxs, end = spacing.s, top = spacing.xs, bottom = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(colors.content.copy(alpha = 0.7f), CircleShape),
        )
        Text(
            text = SimChoice.slotLabel(sim, simName) + " · " + sim.label,
            style = EssageTheme.typography.caption.copy(fontFamily = EssageTheme.typography.fonts.medium, fontWeight = FontWeight.Medium),
            color = colors.contentMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Glyph(GlyphType.ChevronDown, size = 12.dp, color = colors.contentMuted)
    }
    if (picking) {
        SimPickerDialog(
            current = sim.subscriptionId,
            sims = sims,
            onChoose = { id ->
                picking = false
                if (id != sim.subscriptionId) {
                    haptics.tick()
                    onChoose(id)
                }
            },
            onDismiss = { picking = false },
        )
    }
}

/** "Send from": one row per SIM, the current one marked. */
@Composable
internal fun SimPickerDialog(current: Int, sims: List<SimCard>, onChoose: (Int) -> Unit, onDismiss: () -> Unit) {
    val spacing = EssageTheme.spacing
    val simName = rememberSimName()
    EssageDialog(
        title = stringResource(R.string.conv_sim_pick_title),
        onDismiss = onDismiss,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.chipGap)) {
                sims.forEach { option ->
                    Tag(
                        text = SimChoice.slotLabel(option, simName) + " · " + option.label,
                        selected = option.subscriptionId == current,
                        onClick = { onChoose(option.subscriptionId) },
                    )
                }
            }
        },
    ) {
        EssageButton(text = stringResource(R.string.inbox_cancel), onClick = onDismiss, style = EssageButtonStyle.Outline)
    }
}

private const val FLASH_MILLIS = 2_400L

/** Milliseconds from [nowMillis] to the next full minute (a whole minute when it is on one). */
internal fun millisToNextMinute(nowMillis: Long): Long = MINUTE_MILLIS - Math.floorMod(nowMillis, MINUTE_MILLIS)

private const val MINUTE_MILLIS = 60_000L

/**
 * The time now, refreshed at the top of each minute while the screen is showing, and as it comes
 * back to the front. What reads the clock (day separators, "Today 17:00", pending MMS expiry,
 * the mute time) then doesn't freeze on a thread left open.
 */
@Composable
private fun rememberMinuteNow(): State<Long> {
    val now = remember { mutableStateOf(System.currentTimeMillis()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val current = System.currentTimeMillis()
                now.value = current
                delay(millisToNextMinute(current))
            }
        }
    }
    return now
}

/**
 * A new bubble's entrance, driven by [progress] 0 -> 1 on a spring. Outgoing bubbles rise out of
 * the composer below them; incoming ones slide in from their own edge. Read in the draw phase.
 */
private fun Modifier.bubbleEntrance(entry: ConversationEntry, progress: Animatable<Float, AnimationVector1D>, rtl: Boolean): Modifier {
    if (entry !is ConversationEntry.Bubble) return this
    val outgoing = entry.message.direction == Direction.Outgoing
    return this.graphicsLayer {
        val p = progress.value
        val remaining = 1f - p
        alpha = (0.2f + 0.8f * p).coerceIn(0f, 1f)
        // Fade each draw rather than an offscreen layer, which would clip the outgoing bubble's glow.
        compositingStrategy = CompositingStrategy.ModulateAlpha
        if (outgoing) {
            // The end edge: the left in right-to-left, where outgoing bubbles sit.
            transformOrigin = TransformOrigin(if (rtl) 0f else 1f, 1f)
            translationY = remaining * 72.dp.toPx()
            val scale = 0.9f + 0.1f * p
            scaleX = scale
            scaleY = scale
        } else {
            translationX = (if (rtl) remaining else -remaining) * 32.dp.toPx()
        }
    }
}

/** Status label under a run of outgoing messages. */
@Composable
internal fun statusLabel(status: MessageStatus): String? = when (status) {
    MessageStatus.Received -> null
    MessageStatus.Sending -> stringResource(R.string.conv_status_sending)
    MessageStatus.Waiting -> stringResource(R.string.conv_status_waiting)
    MessageStatus.Sent -> stringResource(R.string.conv_status_sent)
    MessageStatus.Delivered -> stringResource(R.string.conv_status_delivered)
    MessageStatus.Failed -> stringResource(R.string.conv_status_failed_retry)
}

/** Names a SIM slot ("SIM 1") in the app language, for [SimChoice.slotLabel]. */
@Composable
private fun rememberSimName(): (Int) -> String {
    val context = LocalContext.current
    val resources = LocalResources.current
    return remember(resources) { { slot: Int -> resources.getString(R.string.conv_sim_slot, slot) } }
}

/** Opens a system settings page built by [intent]; a phone without that page just gets a log line. */
private fun openSystemSettings(context: Context, intent: () -> Intent) {
    try {
        context.startActivity(intent())
    } catch (e: ActivityNotFoundException) {
        Log.w("ConversationScreen", "No settings page for this conversation", e)
    }
}

/** Over the composer while replying: who wrote the message, its first words, and a way out. */
@Composable
private fun ReplyPreview(target: ReplyTarget, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val spacing = EssageTheme.spacing
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .fillMaxWidth()
            .glass(shape, colors)
            .padding(start = spacing.m, end = spacing.xs, top = spacing.xs, bottom = spacing.xs)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        MessageGlyphIcon(MessageGlyph.Reply, size = 16.dp, color = colors.contentMuted)
        Column(Modifier.weight(1f).padding(vertical = spacing.xs)) {
            Text(
                text = stringResource(R.string.conv_replying_to, target.author),
                style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = rememberPersianText(target.snippet),
                style = type.label.copy(textDirection = TextDirection.Content),
                color = colors.contentMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlyphButton(type = GlyphType.Close, label = stringResource(R.string.conv_cancel_reply), onClick = onCancel, size = 36.dp, bordered = false)
    }
}
