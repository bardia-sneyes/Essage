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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.platform.LocalDensity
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
import com.essage.app.attachments.fileKind
import com.essage.app.conversation.BlockDialog
import com.essage.app.conversation.ImageViewer
import com.essage.app.conversation.MuteDialog
import com.essage.app.conversation.MuteDuration
import com.essage.app.conversation.kindLabel
import com.essage.app.essageApp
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
import com.essage.app.ui.Stagger
import com.essage.app.ui.rememberStagger
import com.essage.app.util.SharedFiles
import com.essage.app.util.TimeFormat
import com.essage.app.util.copyPlain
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
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Recipient
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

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
    onBack: () -> Unit,
    /** Opens (or starts) the one-to-one thread with a member of a group. */
    onMessage: (address: String) -> Unit,
    /** The conversation is gone (deleted, or blocked and deleted): leave for the inbox. */
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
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
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val snackbar = remember { EssageSnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = rememberEssageHaptics()
    var renaming by remember { mutableStateOf(false) }
    var muting by remember { mutableStateOf(false) }
    var blocking by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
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

    fun handOff(attachment: Attachment, share: Boolean) {
        scope.launch {
            try {
                val uri = SharedFiles.export(context, attachment.uri.toUri(), attachment.contentType, attachment.name)
                context.startActivity(if (share) SharedFiles.shareIntent(uri, attachment.contentType) else SharedFiles.viewIntent(uri, attachment.contentType))
            } catch (e: ActivityNotFoundException) {
                snackbar.show("No app can open ${kindLabel(attachment.contentType).lowercase()} files")
            } catch (e: IOException) {
                Log.w("ConversationDetails", "Could not export attachment", e)
                snackbar.show("Can't read this attachment")
            }
        }
    }

    val header = state.header
    val single = header.addresses.singleOrNull()
    val actions = DetailsActions(
        onCall = { address -> launch(context, Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", address, null))) },
        onContact = { address -> launch(context, contactIntent(address)) },
        onCopy = { address ->
            copyPlain(context, address, label = "number")
            haptics.confirm()
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) scope.launch { snackbar.show("Copied $address") }
        },
        onRename = { renaming = true },
        onToggleMute = { if (state.mutedUntil != null) viewModel.unmute() else muting = true },
        onTogglePin = {
            haptics.confirm()
            viewModel.togglePin()
        },
        onToggleArchive = viewModel::toggleArchive,
        onNotifications = {
            launch(context, app.notifier.conversations.notificationSettingsIntent(threadId, header.title, single))
        },
        onBubble = {
            launch(context, app.notifier.conversations.bubbleSettingsIntent(threadId, header.title, single))
        },
        onBlock = { if (state.blocked) viewModel.unblock() else blocking = true },
        onSpam = viewModel::toggleSpam,
        onDelete = { deleting = true },
        onMember = { member = it },
        onOpenMedia = { part -> if (part.attachment.isImage) viewing = part.attachment else handOff(part.attachment, share = false) },
        onOpenFile = { part -> handOff(part.attachment, share = false) },
        onOpenLink = { link -> launch(context, Intent(Intent.ACTION_VIEW, link.url.toUri())) },
    )

    DetailsContent(
        threadId = threadId,
        membersHint = membersHint,
        state = state,
        actions = actions,
        snackbar = snackbar,
        onBack = onBack,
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
            title = "Delete conversation?",
            message = "Every message with ${header.title} is removed from this phone.",
            confirmLabel = "Delete",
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
            navigation = { GlyphButton(type = GlyphType.Back, label = "Back", onClick = onBack) },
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
                Monogram(name = header.title, size = 96.dp, modifier = shared)
            }
        }
        Spacer(Modifier.height(spacing.l))
        Text(
            text = header.title.ifEmpty { "Conversation" },
            style = type.headline.copy(textDirection = TextDirection.ContentOrLtr),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = spacing.textInset)
                .semantics { heading() },
        )
        val subtitle = when {
            header.isGroup -> if (header.name != null) header.membersTitle else "${header.addresses.size} people"
            single != null && header.title != single -> single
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
                text = (if (content.messageCount == 1) "1 message" else "${content.messageCount} messages") + " · since " + monthYear(first),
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
                    QuickAction("Call", { actions.onCall(single) }, Modifier.weight(1f)) { size, tint ->
                        MessageGlyphIcon(MessageGlyph.Call, size = size, color = tint)
                    }
                }
                QuickAction(if (header.recipients.firstOrNull()?.displayName != null) "Contact" else "Add", { actions.onContact(single) }, Modifier.weight(1f)) { size, tint ->
                    MessageGlyphIcon(MessageGlyph.Person, size = size, color = tint)
                }
            } else {
                QuickAction(if (header.name != null) "Rename" else "Name", actions.onRename, Modifier.weight(1f)) { size, tint ->
                    MessageGlyphIcon(MessageGlyph.Edit, size = size, color = tint)
                }
            }
            QuickAction(if (muted) "Unmute" else "Mute", actions.onToggleMute, Modifier.weight(1f), active = muted) { size, tint ->
                Glyph(GlyphType.Mute, size = size, color = tint)
            }
            QuickAction(if (state.pinned) "Unpin" else "Pin", actions.onTogglePin, Modifier.weight(1f), active = state.pinned) { size, tint ->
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
                    val s = 1f - 0.08f * press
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
    title: String,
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
            CardLabel(title, trailing = trailing)
            content()
        }
    }
}

private fun LazyListScope.people(state: DetailsState, actions: DetailsActions, stagger: Stagger) {
    val header = state.header
    if (header.addresses.isEmpty()) return
    if (header.isGroup) {
        section("people", "People", stagger, 1, trailing = header.addresses.size.toString()) {
            GroupCard {
                val people = header.recipients.ifEmpty { header.addresses.map { Recipient(it, null, null) } }
                people.forEachIndexed { index, person ->
                    CardRow(
                        title = person.label,
                        subtitle = person.address.takeIf { it != person.label },
                        leading = { Monogram(name = person.label, size = 34.dp) },
                        trailing = { Chevron() },
                        onClick = { actions.onMember(person) },
                        divider = index > 0,
                    )
                }
                CardRow(
                    title = if (header.name != null) "Rename group" else "Name this group",
                    subtitle = header.name ?: "Only you see it, in Essage",
                    leading = { IconTile { size, tint -> MessageGlyphIcon(MessageGlyph.Edit, size = size, color = tint) } },
                    trailing = { Chevron() },
                    onClick = actions.onRename,
                    divider = true,
                )
            }
        }
    } else {
        val address = header.addresses.single()
        section("people", if (isDialable(address)) "Phone number" else "Sender", stagger, 1) {
            GroupCard {
                CardRow(
                    title = address,
                    subtitle = if (isDialable(address)) "Tap to copy" else "A name the sender uses instead of a number · Tap to copy",
                    leading = { IconTile { size, tint -> MessageGlyphIcon(MessageGlyph.Call, size = size, color = tint) } },
                    trailing = { Glyph(GlyphType.Copy, size = 18.dp, color = EssageTheme.colors.contentMuted) },
                    onClick = { actions.onCopy(address) },
                )
            }
        }
    }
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
            "Photos & videos",
            trailing = media.size.toString(),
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
    val shape = RoundedCornerShape(14.dp)
    val attachment = part.attachment
    Box(
        modifier
            .aspectRatio(1f)
            .clip(shape)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.glassBorder, shape)
            .combinedClickable(onClick = onClick, onClickLabel = "Open")
            .semantics { contentDescription = kindLabel(attachment.contentType) + " · " + TimeFormat.dayLabel(part.dateMillis, System.currentTimeMillis()) },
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
    section("files", "Files", stagger, 4, trailing = files.size.toString()) {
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
                    subtitle = fileKind(attachment.name, attachment.contentType) + " · " + TimeFormat.dayLabel(part.dateMillis, System.currentTimeMillis()),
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
    section("links", "Links", stagger, 5, trailing = links.size.toString()) {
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
        Tag(text = "Show all $count", onClick = onClick)
    }
}

private fun LazyListScope.choices(state: DetailsState, actions: DetailsActions, stagger: Stagger) {
    val single = state.header.addresses.singleOrNull()
    section("notifications", "Notifications", stagger, 6) {
        GroupCard {
            val now = System.currentTimeMillis()
            CardRow(
                title = "Mute",
                subtitle = MuteDuration.describe(state.mutedUntil, now) ?: "Sound and a banner for every new text",
                leading = { IconTile(GlyphType.Mute, hue = 0.2f) },
                trailing = { EssageSwitch(checked = state.mutedUntil != null, onCheckedChange = { actions.onToggleMute() }) },
            )
            CardRow(
                title = "Sound & vibration",
                subtitle = "This conversation's own sound, vibration and priority",
                leading = { IconTile(GlyphType.Sparkle, hue = 0.3f) },
                trailing = { Chevron() },
                onClick = actions.onNotifications,
                divider = true,
            )
            CardRow(
                title = "Bubble",
                subtitle = "Keep this conversation floating over other apps",
                leading = { IconTile(GlyphType.Compose, hue = 0.4f) },
                trailing = { Chevron() },
                onClick = actions.onBubble,
                divider = true,
            )
        }
    }
    section("organize", "Inbox", stagger, 7) {
        GroupCard {
            CardRow(
                title = "Pin to top",
                subtitle = "Keep it above every other conversation",
                leading = { IconTile(GlyphType.Pin, hue = 0.5f) },
                trailing = { EssageSwitch(checked = state.pinned, onCheckedChange = { actions.onTogglePin() }) },
            )
            CardRow(
                title = "Archive",
                subtitle = "Out of the inbox until a new text arrives",
                leading = { IconTile(GlyphType.Archive, hue = 0.6f) },
                trailing = { EssageSwitch(checked = state.archived, onCheckedChange = { actions.onToggleArchive() }) },
                divider = true,
            )
        }
    }
    section("safety", if (single != null) "Privacy" else "Conversation", stagger, 8) {
        GroupCard {
            if (single != null) {
                CardRow(
                    title = if (state.blocked) "Unblock" else "Block",
                    subtitle = if (state.blocked) "Texts from this number are dropped" else "Drop every text from this number",
                    leading = { IconTile(GlyphType.Block, danger = !state.blocked) },
                    onClick = actions.onBlock,
                    titleColor = if (state.blocked) Color.Unspecified else EssageTheme.colors.danger,
                )
                CardRow(
                    title = if (state.spam) "Not spam" else "Report spam",
                    subtitle = if (state.spam) "Move it back into your inbox" else "Add the sender to your spam numbers",
                    leading = { IconTile(GlyphType.Block, hue = 0.3f) },
                    onClick = actions.onSpam,
                    divider = true,
                )
            }
            CardRow(
                title = "Delete conversation",
                subtitle = "Remove every message from this phone",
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
        title = if (current == null) "Name this group" else "Rename group",
        message = "Only you see the name, in Essage. The others keep their own.",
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
            EssageButton(text = "Remove name", style = EssageButtonStyle.Outline, onClick = { onSave(null) })
        }
        EssageButton(text = "Cancel", style = EssageButtonStyle.Outline, onClick = onDismiss)
        EssageButton(text = "Save", onClick = { onSave(text.trim().ifEmpty { null }) })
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
        title = person.label,
        message = person.address.takeIf { it != person.label },
        onDismiss = onDismiss,
    ) {
        EssageButton(text = "Copy", style = EssageButtonStyle.Outline, onClick = onCopy)
        EssageButton(text = if (person.displayName != null) "Contact" else "Add contact", style = EssageButtonStyle.Outline, onClick = onContact)
        if (onCall != null) EssageButton(text = "Call", style = EssageButtonStyle.Outline, onClick = onCall)
        EssageButton(text = "Message", onClick = onMessage)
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

private fun monthYear(millis: Long, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofPattern("MMMM yyyy", locale).format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))
