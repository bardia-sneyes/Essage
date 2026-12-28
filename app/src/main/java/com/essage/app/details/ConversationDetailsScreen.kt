package com.essage.app.details

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.annotation.StringRes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.essage.app.attachments.AttachGlyph
import com.essage.app.attachments.AttachIcon
import com.essage.app.attachments.SheenTile
import com.essage.app.attachments.fileKindLabel
import com.essage.app.conversation.BlockDialog
import com.essage.app.conversation.ImageViewer
import com.essage.app.conversation.MuteDialog
import com.essage.app.conversation.MuteDuration
import com.essage.app.conversation.kindLabel
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.essageApp
import com.essage.app.money.MoneyContactCard
import com.essage.app.money.MoneyOfContact
import com.essage.app.money.rememberMoneyState
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.FloatingClearance
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphIcon
import com.essage.app.ui.SharedElement
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.ShowUndoNotices
import com.essage.app.ui.Stagger
import com.essage.app.ui.rememberStagger
import com.essage.app.util.SharedFiles
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
import com.essage.app.util.factLine
import com.essage.app.util.ltr
import com.essage.core.data.MoneyStore
import com.essage.core.data.ParticipantKey
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlassTopBar
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.Bank
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Media tiles shown before "Show all". */
private const val MEDIA_PREVIEW = 6
private const val MEDIA_COLUMNS = 3

/** Files and links shown before "Show all". */
private const val LIST_PREVIEW = 4

@Composable
fun ConversationDetailsScreen(
    threadId: Long,
    titleHint: String?,
    membersHint: Int,
    brandHint: Brand?,
    onBack: () -> Unit,
    /** Opens (or starts) the one-to-one thread with a member of a group. */
    onMessage: (address: String) -> Unit,
    /** The conversation is gone (deleted, or blocked and deleted): leave for the inbox. */
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val app = context.essageApp
    val viewModel: ConversationDetailsViewModel = viewModel {
        ConversationDetailsViewModel(
            threadId = threadId,
            titleHint = titleHint,
            repository = app.telephony.repository,
            prefs = app.data.conversations,
            blocking = app.data.blocking,
            spamLists = app.data.spam,
            drafts = app.data.drafts,
            onThreadDeleted = app.notifier::onThreadDeleted,
            brandHint = brandHint,
            hiddenBrand = { address -> withContext(Dispatchers.IO) { app.brands.hiddenFor(address) } },
            setBrandHidden = { address, hide -> withContext(Dispatchers.IO) { app.brands.setHidden(address, hide) } },
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberEssageHaptics()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var muting by rememberSaveable { mutableStateOf(false) }
    var blocking by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var member by remember { mutableStateOf<Recipient?>(null) }
    var viewing by remember { mutableStateOf<Attachment?>(null) }

    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        try {
            snackbar.show(message)
        } finally {
            if (viewModel.notice.value == message) viewModel.clearNotice()
        }
    }

    ShowUndoNotices(viewModel.undoNotices, snackbar)

    fun handOff(attachment: Attachment, share: Boolean) {
        scope.launch {
            try {
                val uri = SharedFiles.export(context, attachment.uri.toUri(), attachment.contentType, attachment.name)
                context.startActivity(if (share) SharedFiles.shareIntent(uri, attachment.contentType) else SharedFiles.viewIntent(uri, attachment.contentType))
            } catch (e: ActivityNotFoundException) {
                snackbar.show(resources.getString(R.string.media_details_no_app_for_kind, kindLabel(attachment.contentType).lowercase()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // IOException, or SecurityException when the MMS provider refuses after a role change.
                Log.w("ConversationDetails", "Could not export attachment", e)
                snackbar.show(resources.getString(R.string.media_details_cant_read_attachment))
            }
        }
    }

    val header = state.header
    val single = header.addresses.singleOrNull()
    // Rebuilt every recomposition, but the rows get one stable instance that calls the newest, so
    // a state change doesn't recompose every row just because its lambdas are new objects.
    val latestActions = rememberUpdatedState(DetailsActions(
        onCall = { address -> launch(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", address, null))) },
        onContact = { address -> launch(context, contactIntent(address)) },
        onCopy = { address ->
            copyPlain(context, address, label = "number")
            haptics.confirm()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) scope.launch { snackbar.show(resources.getString(R.string.media_details_copied, address)) }
        },
        onRename = { renaming = true },
        onToggleMute = { if (state.mutedUntil != null) viewModel.unmute() else muting = true },
        onTogglePin = {
            haptics.confirm()
            viewModel.togglePin()
        },
        onToggleArchive = viewModel::toggleArchive,
        onNotifications = {
            launch(context, app.notifier.conversations.notificationSettingsIntent(threadId, header.title, single, header.brand))
        },
        onBubble = {
            launch(context, app.notifier.conversations.bubbleSettingsIntent(threadId, header.title, single, header.brand))
        },
        onBlock = { if (state.blocked) viewModel.unblock() else blocking = true },
        onSpam = viewModel::toggleSpam,
        onDelete = { deleting = true },
        onMember = { member = it },
        onOpenMedia = { part -> if (part.attachment.isImage) viewing = part.attachment else handOff(part.attachment, share = false) },
        onOpenFile = { part -> handOff(part.attachment, share = false) },
        onOpenLink = { link -> launch(context, Intent(Intent.ACTION_VIEW, link.url.toUri())) },
        onShowBrand = viewModel::showBrand,
    ))
    val actions = remember { latestActions.stable() }

    DetailsContent(
        threadId = threadId,
        membersHint = membersHint,
        state = state,
        actions = actions,
        snackbar = snackbar,
        onBack = onBack,
        money = single?.let { moneyOf(it, header.title) },
        onMoneyStore = { work -> app.appScope.launch { work(app.money.store) } },
    )

    if (renaming) {
        RenameDialog(
            current = header.name,
            placeholder = header.membersTitle,
            onDismiss = { renaming = false },
            onSave = { name ->
                renaming = false
                viewModel.rename(name)
            },
        )
    }
    if (muting) {
        MuteDialog(
            onDismiss = { muting = false },
            onPick = { duration ->
                muting = false
                viewModel.mute(duration)
            },
        )
    }
    if (blocking && single != null) {
        BlockDialog(
            address = single,
            onDismiss = { blocking = false },
            onBlock = { delete ->
                blocking = false
                viewModel.block(deleteThread = delete, onDeleted = onDeleted)
            },
        )
    }
    if (deleting) {
        ConfirmDialog(
            title = stringResource(R.string.media_details_delete_title),
            message = stringResource(R.string.media_details_delete_message, header.title),
            confirmLabel = stringResource(R.string.media_details_delete_confirm),
            onConfirm = {
                deleting = false
                haptics.confirm()
                viewModel.deleteThread(onDeleted)
            },
            onDismiss = { deleting = false },
        )
    }
    member?.let { person ->
        MemberDialog(
            person = person,
            onDismiss = { member = null },
            onMessage = {
                member = null
                onMessage(person.address)
            },
            onCall = if (isDialable(person.address)) ({
                member = null
                actions.onCall(person.address)
            }) else null,
            onContact = {
                member = null
                actions.onContact(person.address)
            },
            onCopy = {
                member = null
                actions.onCopy(person.address)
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
}

/** What there is to say about payments to [address]; null with Financials off, for a bank, or before any bank text. */
@Composable
private fun moneyOf(address: String, title: String): MoneyOfContact? {
    if (!LocalContext.current.essageApp.money.enabled || Bank.of(address) != null) return null
    val state = rememberMoneyState()?.takeIf { it.book.entries.isNotEmpty() } ?: return null
    return remember(state, address, title) { MoneyOfContact(ParticipantKey.normalize(address), title, state) }
}

/** What the details screen's rows and buttons do. */
internal class DetailsActions(
    val onCall: (String) -> Unit,
    val onContact: (String) -> Unit,
    val onCopy: (String) -> Unit,
    val onRename: () -> Unit,
    val onToggleMute: () -> Unit,
    val onTogglePin: () -> Unit,
    val onToggleArchive: () -> Unit,
    val onNotifications: () -> Unit,
    val onBubble: () -> Unit,
    val onBlock: () -> Unit,
    val onSpam: () -> Unit,
    val onDelete: () -> Unit,
    val onMember: (Recipient) -> Unit,
    val onOpenMedia: (SharedPart) -> Unit,
    val onOpenFile: (SharedPart) -> Unit,
    val onOpenLink: (SharedLink) -> Unit,
    val onShowBrand: (show: Boolean) -> Unit = {},
)

/** One instance that never changes but always forwards to the actions [this] currently holds. */
internal fun State<DetailsActions>.stable() = DetailsActions(
    onCall = { value.onCall(it) },
    onContact = { value.onContact(it) },
    onCopy = { value.onCopy(it) },
    onRename = { value.onRename() },
    onToggleMute = { value.onToggleMute() },
    onTogglePin = { value.onTogglePin() },
    onToggleArchive = { value.onToggleArchive() },
    onNotifications = { value.onNotifications() },
    onBubble = { value.onBubble() },
    onBlock = { value.onBlock() },
    onSpam = { value.onSpam() },
    onDelete = { value.onDelete() },
    onMember = { value.onMember(it) },
    onOpenMedia = { value.onOpenMedia(it) },
    onOpenFile = { value.onOpenFile(it) },
    onOpenLink = { value.onOpenLink(it) },
    onShowBrand = { value.onShowBrand(it) },
)

/**
 * The thread's face (a large monogram that flies in from the conversation header, its name and
 * a row of quick actions) over grouped cards: people, shared media, files and links, then the
 * per-thread choices. The bar frosts over as the face scrolls away.
 */
@Composable
internal fun DetailsContent(
    threadId: Long,
    membersHint: Int,
    state: DetailsState,
    actions: DetailsActions,
    snackbar: EssageSnackbarHostState,
    onBack: () -> Unit,
    money: MoneyOfContact? = null,
    onMoneyStore: (suspend (MoneyStore) -> Unit) -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val backdrop = rememberBackdrop()
    val stagger = rememberStagger()
    val collapseDistance = with(density) { 140.dp.toPx() }
    val collapse by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) 1f else (listState.firstVisibleItemScrollOffset / collapseDistance).coerceIn(0f, 1f)
        }
    }
    val header = state.header
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 60.dp
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var allMedia by rememberSaveable { mutableStateOf(false) }
    var allFiles by rememberSaveable { mutableStateOf(false) }
    var allLinks by rememberSaveable { mutableStateOf(false) }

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
                    .height(420.dp)
                    .graphicsLayer { translationY = -collapse * 60.dp.toPx() },
                intensity = 0.8f,
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = topInset, bottom = bottomInset + FloatingClearance),
            ) {
                item(key = "hero", contentType = "hero") {
                    Hero(
                        threadId = threadId,
                        members = if (header.addresses.isNotEmpty()) header.addresses.size else membersHint,
                        state = state,
                        actions = actions,
                        collapse = { collapse },
                        modifier = with(stagger) { Modifier.enter("hero", 0) },
                    )
                }
                people(state, actions, stagger)
                if (money != null) {
                    section("money", R.string.money_title, stagger, 2) { MoneyContactCard(money, onMoneyStore) }
                }
                val content = state.content
                if (content != null) {
                    media(content.media, allMedia, { allMedia = true }, actions, stagger)
                    files(content.files, allFiles, { allFiles = true }, actions, stagger)
                    links(content.links, allLinks, { allLinks = true }, actions, stagger)
                }
                choices(state, actions, stagger)
            }
        }
        GlassTopBar(
            title = header.title,
            collapse = { collapse },
            backdrop = backdrop,
            navigation = { GlyphButton(type = GlyphType.Back, label = stringResource(R.string.media_back), onClick = onBack) },
        )
        EssageSnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(spacing.gutter),
        )
    }
}

@Composable
private fun Hero(
    threadId: Long,
    members: Int,
    state: DetailsState,
    actions: DetailsActions,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val header = state.header
    val single = header.addresses.singleOrNull()
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                val c = collapse().coerceIn(0f, 1f)
                alpha = 1f - c * 0.9f
                val s = 1f - 0.06f * c
                scaleX = s
                scaleY = s
            }
            .padding(horizontal = spacing.gutter)
            .padding(top = spacing.s, bottom = spacing.l),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SharedElement(SharedKeys.monogram(threadId)) { shared ->
            if (members > 1) {
                GroupMonogram(count = members, size = 96.dp, modifier = shared)
            } else {
                SenderAvatar(name = header.title, brand = header.brand, size = 96.dp, modifier = shared)
            }
        }
        Spacer(Modifier.height(spacing.l))
        Text(
            text = header.title.ifEmpty { stringResource(R.string.media_details_conversation) },
            style = type.headline.copy(textDirection = TextDirection.ContentOrLtr),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            // As wide as the page: sized to the text, a short Persian name could still break in two.
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = spacing.textInset)
                .semantics { heading() },
        )
        val subtitle = when {
            header.isGroup -> if (header.name != null) ltr(header.membersTitle) else pluralStringResource(R.plurals.media_details_people_count, header.addresses.size, header.addresses.size)
            single != null && header.title != single -> ltr(single)
            else -> null
        }
        if (subtitle != null) {
            Spacer(Modifier.height(spacing.xs))
            Text(
                text = subtitle,
                style = type.label.copy(textDirection = TextDirection.ContentOrLtr),
                color = colors.contentMuted,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = spacing.textInset),
            )
        }
        val content = state.content
        val first = content?.firstMillis
        if (content != null && content.messageCount > 0 && first != null) {
            Spacer(Modifier.height(spacing.xs))
            Text(
                text = pluralStringResource(R.plurals.media_details_messages_since, content.messageCount, content.messageCount, TimeFormat.monthYear(first)),
                style = type.caption,
                color = colors.contentMuted,
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(spacing.xl))
        Row(
            Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            val muted = state.mutedUntil != null
            if (single != null) {
                if (isDialable(single)) {
                    QuickAction(stringResource(R.string.media_call), { actions.onCall(single) }, Modifier.weight(1f)) { size, tint ->
                        MessageGlyphIcon(MessageGlyph.Call, size = size, color = tint)
                    }
                }
                QuickAction(stringResource(if (header.recipients.firstOrNull()?.displayName != null) R.string.media_contact else R.string.media_details_add), { actions.onContact(single) }, Modifier.weight(1f)) { size, tint ->
                    MessageGlyphIcon(MessageGlyph.Person, size = size, color = tint)
                }
            } else {
                QuickAction(stringResource(if (header.name != null) R.string.media_details_rename else R.string.media_details_name), actions.onRename, Modifier.weight(1f)) { size, tint ->
                    MessageGlyphIcon(MessageGlyph.Edit, size = size, color = tint)
                }
            }
            QuickAction(stringResource(if (muted) R.string.media_details_unmute_action else R.string.media_details_mute_action), actions.onToggleMute, Modifier.weight(1f), active = muted) { size, tint ->
                Glyph(GlyphType.Mute, size = size, color = tint)
            }
            QuickAction(stringResource(if (state.pinned) R.string.media_details_unpin_action else R.string.media_details_pin_action), actions.onTogglePin, Modifier.weight(1f), active = state.pinned) { size, tint ->
                Glyph(GlyphType.Pin, size = size, color = tint)
            }
        }
    }
}

/** A round glass button with its label under it; [active] fills it, for a choice that is on. */
@Composable
private fun QuickAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    icon: @Composable (Dp, Color) -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 1f else 0f, EssageMotion.snappy<Float>().orSnap(reduced), label = "quickActionPress")
    val on by animateFloatAsState(if (active) 1f else 0f, EssageMotion.bouncy<Float>().orSnap(reduced), label = "quickActionOn")
    Column(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = interaction, indication = null, role = Role.Button) {
                haptics.press()
                onClick()
            }
            .padding(vertical = spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .graphicsLayer {
                    val s = 1f - (1f - EssageMotion.ICON_PRESS_SCALE) * press
                    scaleX = s
                    scaleY = s
                }
                .glass(CircleShape, colors)
                .background(colors.content.copy(alpha = on.coerceIn(0f, 1f)), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            icon(22.dp, androidx.compose.ui.graphics.lerp(colors.content, colors.background, on.coerceIn(0f, 1f)))
        }
        Text(
            text = label,
            style = EssageTheme.typography.caption.copy(fontFamily = EssageTheme.typography.fonts.medium, fontWeight = FontWeight.Medium),
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun LazyListScope.section(
    key: String,
    @StringRes title: Int,
    stagger: Stagger,
    index: Int,
    trailing: String? = null,
    content: @Composable () -> Unit,
) {
    item(key = key, contentType = "section") {
        Column(
            with(stagger) { Modifier.enter(key, index) }
                .padding(horizontal = EssageTheme.spacing.gutter),
        ) {
            CardLabel(stringResource(title), trailing = trailing)
            content()
        }
    }
}

private fun LazyListScope.people(state: DetailsState, actions: DetailsActions, stagger: Stagger) {
    val header = state.header
    if (header.addresses.isEmpty()) return
    if (header.isGroup) {
        section("people", R.string.media_people, stagger, 1, trailing = localDigits(header.addresses.size)) {
            GroupCard {
                val people = header.recipients.ifEmpty { header.addresses.map { Recipient(it, null, null) } }
                people.forEachIndexed { index, person ->
                    CardRow(
                        title = if (person.label == person.address) ltr(person.label) else person.label,
                        subtitle = person.address.takeIf { it != person.label }?.let(::ltr),
                        leading = { SenderAvatar(name = person.label, brand = person.brand, size = 34.dp) },
                        trailing = { Chevron() },
                        onClick = { actions.onMember(person) },
                        divider = index > 0,
                    )
                }
                CardRow(
                    title = stringResource(if (header.name != null) R.string.media_details_rename_group else R.string.media_details_name_group),
                    subtitle = header.name ?: stringResource(R.string.media_details_name_private),
                    leading = { IconTile { size, tint -> MessageGlyphIcon(MessageGlyph.Edit, size = size, color = tint) } },
                    trailing = { Chevron() },
                    onClick = actions.onRename,
                    divider = true,
                )
            }
        }
    } else {
        val address = header.addresses.single()
        section("people", if (isDialable(address)) R.string.media_details_phone_number else R.string.media_details_sender, stagger, 1) {
            GroupCard {
                CardRow(
                    title = ltr(address),
                    subtitle = stringResource(if (isDialable(address)) R.string.media_details_tap_to_copy else R.string.media_details_sender_name_copy),
                    leading = { IconTile { size, tint -> MessageGlyphIcon(MessageGlyph.Call, size = size, color = tint) } },
                    trailing = { Glyph(GlyphType.Copy, size = 18.dp, color = EssageTheme.colors.contentMuted) },
                    onClick = { actions.onCopy(address) },
                )
                BrandRow(header, address, actions)
            }
        }
    }
}

/** Says where a business's name and logo come from, and turns them off (or back on) for this sender. */
@Composable
private fun BrandRow(header: DetailsHeader, address: String, actions: DetailsActions) {
    val hidden = header.hiddenBrand
    if (header.brand == null && hidden == null) return
    CardRow(
        title = if (hidden != null) stringResource(R.string.brands_details_show, hidden.name) else stringResource(R.string.brands_details_hide, ltr(address)),
        subtitle = stringResource(if (hidden != null) R.string.brands_details_show_note else R.string.brands_details_hide_note),
        subtitleMaxLines = 4,
        leading = { IconTile { size, tint -> MessageGlyphIcon(MessageGlyph.Info, size = size, color = tint) } },
        onClick = { actions.onShowBrand(hidden != null) },
        divider = true,
    )
}

private fun LazyListScope.media(
    media: List<SharedPart>,
    showAll: Boolean,
    onShowAll: () -> Unit,
    actions: DetailsActions,
    stagger: Stagger,
) {
    if (media.isEmpty()) return
    val shown = if (showAll) media else media.take(MEDIA_PREVIEW)
    item(key = "media-label", contentType = "label") {
        CardLabel(
            stringResource(R.string.media_details_photos_videos),
            trailing = localDigits(media.size),
            modifier = with(stagger) { Modifier.enter("media-label", 2) }.padding(horizontal = EssageTheme.spacing.gutter),
        )
    }
    // One lazy row per line of tiles, so a thread with hundreds of pictures scrolls lightly.
    shown.chunked(MEDIA_COLUMNS).forEachIndexed { row, parts ->
        item(key = "media-$row", contentType = "media-row") {
            val spacing = EssageTheme.spacing
            Row(
                with(stagger) { Modifier.enter("media-$row", 3 + row.coerceAtMost(3)) }
                    .padding(horizontal = spacing.gutter)
                    .padding(bottom = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                parts.forEach { part ->
                    MediaTile(part, onClick = { actions.onOpenMedia(part) }, modifier = Modifier.weight(1f))
                }
                repeat(MEDIA_COLUMNS - parts.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (!showAll && media.size > MEDIA_PREVIEW) {
        item(key = "media-more", contentType = "more") {
            ShowAll(media.size, onShowAll)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaTile(part: SharedPart, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val attachment = part.attachment
    val openLabel = stringResource(R.string.media_open)
    val kind = kindLabel(attachment.contentType)
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.glassBorder, shape)
            .combinedClickable(onClick = onClick, onClickLabel = openLabel)
            .semantics { contentDescription = kind + " · " + TimeFormat.dayLabel(part.dateMillis, System.currentTimeMillis()) },
        contentAlignment = Alignment.Center,
    ) {
        if (attachment.isImage) {
            AsyncImage(
                model = attachment.uri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                Modifier
                    .size(40.dp)
                    .glass(CircleShape, colors),
                contentAlignment = Alignment.Center,
            ) {
                AttachGlyph(AttachIcon.Play, size = 18.dp, color = colors.content)
            }
        }
    }
}

private fun LazyListScope.files(
    files: List<SharedPart>,
    showAll: Boolean,
    onShowAll: () -> Unit,
    actions: DetailsActions,
    stagger: Stagger,
) {
    if (files.isEmpty()) return
    val shown = if (showAll) files else files.take(LIST_PREVIEW)
    section("files", R.string.media_details_files, stagger, 4, trailing = localDigits(files.size)) {
        GroupCard {
            shown.forEachIndexed { index, part ->
                val attachment = part.attachment
                val icon = when {
                    attachment.isAudio -> AttachIcon.Mic
                    attachment.isContactCard -> AttachIcon.Contact
                    else -> AttachIcon.File
                }
                CardRow(
                    title = attachment.name ?: kindLabel(attachment.contentType),
                    subtitle = factLine(fileKindLabel(attachment.name, attachment.contentType), TimeFormat.dayLabel(part.dateMillis, System.currentTimeMillis())),
                    leading = { SheenTile(icon, size = 34.dp) },
                    trailing = { Glyph(GlyphType.Share, size = 16.dp, color = EssageTheme.colors.contentMuted) },
                    onClick = { actions.onOpenFile(part) },
                    divider = index > 0,
                )
            }
        }
    }
    if (!showAll && files.size > LIST_PREVIEW) {
        item(key = "files-more", contentType = "more") { ShowAll(files.size, onShowAll) }
    }
}

private fun LazyListScope.links(
    links: List<SharedLink>,
    showAll: Boolean,
    onShowAll: () -> Unit,
    actions: DetailsActions,
    stagger: Stagger,
) {
    if (links.isEmpty()) return
    val shown = if (showAll) links else links.take(LIST_PREVIEW)
    section("links", R.string.media_details_links, stagger, 5, trailing = localDigits(links.size)) {
        GroupCard {
            shown.forEachIndexed { index, link ->
                CardRow(
                    title = link.host,
                    subtitle = link.url,
                    subtitleMaxLines = 1,
                    leading = { IconTile(hue = 0.4f) { size, tint -> MessageGlyphIcon(MessageGlyph.Link, size = size, color = tint) } },
                    trailing = { Chevron() },
                    onClick = { actions.onOpenLink(link) },
                    divider = index > 0,
                )
            }
        }
    }
    if (!showAll && links.size > LIST_PREVIEW) {
        item(key = "links-more", contentType = "more") { ShowAll(links.size, onShowAll) }
    }
}

@Composable
private fun ShowAll(count: Int, onClick: () -> Unit) {
    val spacing = EssageTheme.spacing
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.gutter, vertical = spacing.s),
        contentAlignment = Alignment.Center,
    ) {
        Tag(text = stringResource(R.string.media_details_show_all, count), onClick = onClick)
    }
}

private fun LazyListScope.choices(state: DetailsState, actions: DetailsActions, stagger: Stagger) {
    val single = state.header.addresses.singleOrNull()
    section("notifications", R.string.media_details_notifications, stagger, 6) {
        GroupCard {
            val now = System.currentTimeMillis()
            CardRow(
                title = stringResource(R.string.media_details_mute),
                subtitle = MuteDuration.describe(
                    state.mutedUntil,
                    now,
                    muted = stringResource(R.string.conv_muted),
                    mutedUntil = stringResource(R.string.conv_muted_until).let { template -> { template.format(it) } },
                ) ?: stringResource(R.string.media_details_mute_off),
                leading = { IconTile(GlyphType.Mute, hue = 0.2f) },
                trailing = { EssageSwitch(checked = state.mutedUntil != null, onCheckedChange = { actions.onToggleMute() }) },
                // The whole row toggles and reads as one switch, as on the settings screens.
                checked = state.mutedUntil != null,
                onCheckedChange = { actions.onToggleMute() },
            )
            CardRow(
                title = stringResource(R.string.media_details_sound),
                subtitle = stringResource(R.string.media_details_sound_detail),
                leading = { IconTile(GlyphType.Sparkle, hue = 0.3f) },
                trailing = { Chevron() },
                onClick = actions.onNotifications,
                divider = true,
            )
            CardRow(
                title = stringResource(R.string.media_details_bubble),
                subtitle = stringResource(R.string.media_details_bubble_detail),
                leading = { IconTile(GlyphType.Compose, hue = 0.4f) },
                trailing = { Chevron() },
                onClick = actions.onBubble,
                divider = true,
            )
        }
    }
    section("organize", R.string.media_details_inbox, stagger, 7) {
        GroupCard {
            CardRow(
                title = stringResource(R.string.media_details_pin),
                subtitle = stringResource(R.string.media_details_pin_detail),
                leading = { IconTile(GlyphType.Pin, hue = 0.5f) },
                trailing = { EssageSwitch(checked = state.pinned, onCheckedChange = { actions.onTogglePin() }) },
                checked = state.pinned,
                onCheckedChange = { actions.onTogglePin() },
            )
            CardRow(
                title = stringResource(R.string.media_details_archive),
                subtitle = stringResource(R.string.media_details_archive_detail),
                leading = { IconTile(GlyphType.Archive, hue = 0.6f) },
                trailing = { EssageSwitch(checked = state.archived, onCheckedChange = { actions.onToggleArchive() }) },
                checked = state.archived,
                onCheckedChange = { actions.onToggleArchive() },
                divider = true,
            )
        }
    }
    section("safety", if (single != null) R.string.media_details_privacy else R.string.media_details_conversation, stagger, 8) {
        GroupCard {
            if (single != null) {
                CardRow(
                    title = stringResource(if (state.blocked) R.string.media_details_unblock else R.string.media_details_block),
                    subtitle = stringResource(if (state.blocked) R.string.media_details_blocked_detail else R.string.media_details_block_detail),
                    leading = { IconTile(GlyphType.Block, danger = !state.blocked) },
                    onClick = actions.onBlock,
                    titleColor = if (state.blocked) Color.Unspecified else EssageTheme.colors.danger,
                )
                CardRow(
                    title = stringResource(if (state.spam) R.string.media_details_not_spam else R.string.media_details_report_spam),
                    subtitle = stringResource(if (state.spam) R.string.media_details_not_spam_detail else R.string.media_details_report_spam_detail),
                    leading = { IconTile(GlyphType.Block, hue = 0.3f) },
                    onClick = actions.onSpam,
                    divider = true,
                )
            }
            CardRow(
                title = stringResource(R.string.media_details_delete),
                subtitle = stringResource(R.string.media_details_delete_detail),
                leading = { IconTile(GlyphType.Trash, danger = true) },
                onClick = actions.onDelete,
                titleColor = EssageTheme.colors.danger,
                divider = single != null,
            )
        }
    }
}

@Composable
private fun RenameDialog(current: String?, placeholder: String, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current.orEmpty()) }
    EssageDialog(
        title = stringResource(if (current == null) R.string.media_details_name_group else R.string.media_details_rename_group),
        message = stringResource(R.string.media_details_rename_message),
        onDismiss = onDismiss,
        content = {
            EssageTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NAME) },
                placeholder = placeholder,
                modifier = Modifier.fillMaxWidth(),
            )
        },
    ) {
        if (current != null) {
            EssageButton(text = stringResource(R.string.media_details_remove_name), style = EssageButtonStyle.Outline, onClick = { onSave(null) })
        }
        EssageButton(text = stringResource(R.string.media_cancel), style = EssageButtonStyle.Outline, onClick = onDismiss)
        EssageButton(text = stringResource(R.string.media_details_save), onClick = { onSave(text.trim().ifEmpty { null }) })
    }
}

private const val MAX_NAME = 60

@Composable
private fun MemberDialog(
    person: Recipient,
    onDismiss: () -> Unit,
    onMessage: () -> Unit,
    onCall: (() -> Unit)?,
    onContact: () -> Unit,
    onCopy: () -> Unit,
) {
    EssageDialog(
        title = if (person.label == person.address) ltr(person.label) else person.label,
        message = person.address.takeIf { it != person.label }?.let(::ltr),
        onDismiss = onDismiss,
    ) {
        EssageButton(text = stringResource(R.string.media_details_copy), style = EssageButtonStyle.Outline, onClick = onCopy)
        EssageButton(text = stringResource(if (person.displayName != null) R.string.media_contact else R.string.media_details_add_contact), style = EssageButtonStyle.Outline, onClick = onContact)
        if (onCall != null) EssageButton(text = stringResource(R.string.media_call), style = EssageButtonStyle.Outline, onClick = onCall)
        EssageButton(text = stringResource(R.string.media_details_message), onClick = onMessage)
    }
}

/** A phone number (digits, maybe a leading +), not a sender name like "BANK". */
internal fun isDialable(address: String): Boolean =
    address.count { it.isDigit() } >= 3 && address.none { it.isLetter() }

/** Opens the contact for [address], or offers to add it when there is none. */
private fun contactIntent(address: String): Intent {
    val uri = if ('@' in address) Uri.fromParts("mailto", address, null) else Uri.fromParts("tel", address, null)
    return Intent(ContactsContract.Intents.SHOW_OR_CREATE_CONTACT, uri)
}

private fun launch(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Log.w("ConversationDetails", "Nothing handles ${intent.action}", e)
    }
}

