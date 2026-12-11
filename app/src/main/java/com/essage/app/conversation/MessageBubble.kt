package com.essage.app.conversation

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.designsystem.theme.rememberPersianText
import com.essage.core.designsystem.theme.directionOf
import com.essage.core.designsystem.theme.withPersianFont
import androidx.compose.ui.res.stringResource
import com.essage.app.R
import com.essage.app.linkpreview.LinkCard
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkInteractionListener
import android.content.ActivityNotFoundException
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.essage.app.attachments.LocationPart
import com.essage.app.search.SearchText
import com.essage.app.util.Links
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.component.softShadow
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageShapes
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ExtractionType
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessageStatus
import kotlinx.coroutines.delay

/**
 * Outgoing: the brand gradient on the end side, glowing softly. Incoming: a raised surface on
 * the start side. Bubbles of one run hug each other: the corners where they meet tighten, and
 * the last bubble of a run keeps one sharper corner toward its sender instead of a tail.
 * A detected code is highlighted in the text and offered as a Copy chip underneath.
 * MMS media stacks above the text; group threads name the sender above each incoming run.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun MessageBubble(
    entry: ConversationEntry.Bubble,
    /** "SIM 1" etc. by subscription id; empty on single-SIM phones. */
    simMarkers: Map<Int, String>,
    now: Long,
    /** Briefly ringed in the accent: the message a search hit pointed at. */
    flash: Boolean,
    /** Search text to mark inside the body. */
    highlight: String?,
    onLongPress: () -> Unit,
    onRetry: () -> Unit,
    onCopyCode: (String) -> Unit,
    onOpenAttachment: (Attachment) -> Unit,
    onDownload: () -> Unit,
    /** A chip under an incoming message was tapped (copy an amount, track a parcel...). */
    onChip: (ChipAction) -> Unit = {},
    /** "Not the code?" next to the Copy chip: pick the right number, or say there is none. */
    onWrongCode: () -> Unit = {},
    /** "Cancel sending" under an outgoing message that is still waiting or sending. */
    onCancelSending: () -> Unit = {},
    /** Messages are being picked: taps toggle this one instead of opening or retrying. */
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    /** Shows a small star by the time. */
    starred: Boolean = false,
    /** The quote above a reply was tapped: show the message it came from. */
    onQuoteClick: (String) -> Unit = {},
    /** Drag the bubble toward the end edge to reply to it; null turns the gesture off. */
    onSwipeReply: (() -> Unit)? = null,
    /**
     * Show a card for the first link in the text (off for spam). Whether it loads by itself or waits
     * for a tap depends on the sender: only saved contacts and the user's own messages load by themselves.
     */
    linkPreview: Boolean = false,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val message = entry.message
    val outgoing = message.direction == Direction.Outgoing
    val failed = message.status == MessageStatus.Failed
    val align = if (outgoing) Alignment.End else Alignment.Start
    val code = entry.code

    val codeStyle = SpanStyle(
        background = colors.accent.copy(alpha = if (colors.isDark) 0.28f else 0.14f),
        color = colors.accentText,
        fontFamily = type.fonts.semiBold,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )
    val match = SpanStyle(
        background = if (outgoing) colors.onAccent.copy(alpha = 0.16f) else colors.accent.copy(alpha = 0.16f),
        fontFamily = type.fonts.semiBold,
        fontWeight = FontWeight.SemiBold,
    )
    val persian = type.fonts.persian
    // Links open through our own listener: while picking a tap selects the bubble, and a phone with
    // no app for the link (no mail app, say) must not crash on the thrown exception.
    val uriHandler = LocalUriHandler.current
    val picking by rememberUpdatedState(selectionMode)
    val toggle by rememberUpdatedState(onToggleSelect)
    val onLink = remember(uriHandler) {
        LinkInteractionListener { link ->
            if (picking) {
                toggle()
            } else if (link is LinkAnnotation.Url) {
                try {
                    uriHandler.openUri(link.url)
                } catch (e: IllegalArgumentException) {
                    // Nothing on the phone opens it.
                } catch (e: ActivityNotFoundException) {
                }
            }
        }
    }
    val body = remember(entry.text, code, codeStyle, highlight, match, entry.extractions, persian, onLink) {
        annotate(entry.text, code, codeStyle, highlight, match, entry.extractions, onLink).withPersianFont(persian)
    }
    val reduced = EssageTheme.reducedMotion
    val ring by animateFloatAsState(
        targetValue = if (flash) 1f else 0f,
        animationSpec = EssageMotion.standard<Float>().orSnap(reduced),
        label = "bubbleFlash",
    )
    val shape = bubbleShape(outgoing, entry.startsRun, entry.endsRun)
    val picked by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = EssageMotion.bouncy<Float>().orSnap(reduced),
        label = "bubbleSelected",
    )
    val inset by animateDpAsState(
        targetValue = if (selectionMode) spacing.s else 0.dp,
        animationSpec = EssageMotion.standard<Dp>().orSnap(reduced),
        label = "bubbleInset",
    )
    val starredLabel = stringResource(R.string.conv_starred)
    // A status change seen on screen plays (the label rolls, "Not sent" shakes); a bubble scrolled
    // back into view shows its status as it is. [liveStatus] is true for the composition that first
    // sees a new status.
    var seenStatus by remember(message.id) { mutableStateOf(message.status) }
    val liveStatus = seenStatus != message.status
    val shake = remember { Animatable(0f) }
    if (outgoing) {
        val haptics = rememberEssageHaptics()
        LaunchedEffect(message.status) {
            val was = seenStatus
            seenStatus = message.status
            if (was != message.status && message.status == MessageStatus.Failed) {
                haptics.threshold()
                // One small side-to-side shake, dying out.
                if (!reduced) shake.animateTo(0f, FailShake, initialVelocity = 260f)
            }
        }
    }
    // Brand face to danger face: a crossfade, not a cut. Starts settled, so only a live failure fades.
    val failure by animateFloatAsState(
        targetValue = if (failed) 1f else 0f,
        animationSpec = EssageMotion.crossfade<Float>().orSnap(reduced),
        label = "bubbleFailure",
    )
    // Still on its way: a touch see-through, solid once the text is out.
    val landing = animateFloatAsState(
        targetValue = if (outgoing && message.status.isOnItsWay) IN_FLIGHT_ALPHA else 1f,
        animationSpec = EssageMotion.crossfade<Float>().orSnap(reduced),
        label = "bubbleLanding",
    )
    // The star pops only when starred while on screen, not each time the bubble scrolls back in.
    val starArrives = remember(message.id) { !starred }
    val onRetryOrToggle: () -> Unit = if (selectionMode) onToggleSelect else onRetry
    val retryLabel = stringResource(R.string.conv_load_retry)
    val tint = colors.content

    SwipeToReply(enabled = onSwipeReply != null && !selectionMode, onReply = { onSwipeReply?.invoke() }) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = if (entry.startsRun) spacing.s else 1.5.dp, bottom = if (entry.showMeta) spacing.xs else 1.5.dp)
            .drawBehind {
                if (picked > 0f) {
                    drawRoundRect(
                        color = tint.copy(alpha = 0.06f * picked.coerceIn(0f, 1f)),
                        cornerRadius = CornerRadius(18.dp.toPx()),
                    )
                }
            }
            // While picking, the bubble sits inside its highlight with room on every side. It moves
            // in by layout, not by scaling, so its fill, border and shadow stay one shape. The spring
            // dips just below zero on its way back when selecting ends, and padding can't be negative.
            .padding(inset.coerceAtLeast(0.dp))
            .then(
                if (selectionMode) {
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleSelect,
                        onLongClick = onLongPress,
                        onClickLabel = stringResource(if (selected) R.string.conv_deselect else R.string.conv_select),
                    )
                } else {
                    Modifier
                },
            )
            .semantics { if (selectionMode) this.selected = selected },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = selectionMode,
            enter = expandHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced)) + fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)),
            exit = shrinkHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced)) + fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)),
        ) {
            SelectionCheck(selected = selected, modifier = Modifier.padding(end = spacing.m))
        }
        Column(
            Modifier
                .weight(1f),
            horizontalAlignment = align,
        ) {
            Column(Modifier.fillMaxWidth(0.8f), horizontalAlignment = align) {
                if (entry.sender != null) {
                    Text(
                        text = entry.sender,
                        style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = spacing.bubbleH, end = spacing.bubbleH, bottom = spacing.xs),
                    )
                }
                val pending = message.pendingDownload
                if (pending != null) {
                    PendingMmsBlock(pending = pending, now = now, onDownload = onDownload)
                }
                // A failed message retries from any of its parts.
                val openOrRetry: (Attachment) -> Unit = {
                    when {
                        selectionMode -> onToggleSelect()
                        failed -> onRetry()
                        else -> onOpenAttachment(it)
                    }
                }
                message.attachments.forEach { attachment ->
                    if (attachment.isImage) {
                        ImageThumbnail(
                            model = attachment.uri,
                            description = attachment.name ?: stringResource(R.string.conv_picture),
                            onClick = { openOrRetry(attachment) },
                            onLongClick = onLongPress,
                            modifier = Modifier.padding(bottom = spacing.xs),
                        )
                    } else {
                        Box(Modifier.padding(bottom = spacing.xs)) {
                            AttachmentTile(
                                attachment = attachment,
                                onClick = { openOrRetry(attachment) },
                                onLongClick = onLongPress,
                            )
                        }
                    }
                }
                // A shared location ("📍 lat,lon <maps link>") gets a small map card above its text.
                // The padding sits on the card itself: a message with no location adds no gap.
                SelectionShield(selectionMode, onToggleSelect, onLongPress) {
                    LocationPart(body = message.body, onLongClick = onLongPress, modifier = Modifier.padding(bottom = spacing.xs))
                }
                val hasText = entry.text.isNotEmpty() || !message.subject.isNullOrBlank()
                // A message with nothing to show still gets an empty bubble, so it can be long-pressed.
                if (hasText || (pending == null && message.attachments.isEmpty())) {
                    val face = when {
                        outgoing && failure >= 1f -> Modifier
                            .background(colors.danger.copy(alpha = if (colors.isDark) 0.16f else 0.10f), shape)
                            .border(1.dp, colors.danger.copy(alpha = 0.55f), shape)
                        outgoing -> {
                            // [failure] is 0 for a normal bubble; between 0 and 1 the brand face fades
                            // out under the danger one.
                            val brand = 1f - failure
                            Modifier
                                .glow(shape, 16.dp, brush = colors.brand, offsetY = 6.dp, alpha = (if (entry.endsRun) 0.14f else 0.08f) * brand)
                                .background(outgoingBrush(colors.brandStart, colors.brandMid, colors.brandEnd), shape, alpha = brand)
                                .background(colors.danger.copy(alpha = (if (colors.isDark) 0.16f else 0.10f) * failure), shape)
                                .border(1.dp, colors.danger.copy(alpha = 0.55f * failure), shape)
                        }
                        else -> Modifier
                            .softShadow(shape, EssageTheme.elevation.low, colors.shadow, enabled = !colors.isDark)
                            .background(colors.incoming, shape)
                            .border(1.dp, colors.glassBorder, shape)
                    }
                    val ink = if (outgoing) lerp(colors.onAccent, colors.content, failure) else colors.content
                    ReactionOverlay(entry.reactions, outgoing) {
                    Box(
                        Modifier
                            .graphicsLayer {
                                translationX = shake.value.dp.toPx()
                                alpha = landing.value
                                // Fades the glow with the fill instead of clipping it to an offscreen layer.
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            }
                            .then(face)
                            .gradientBorder(2.dp, Brush.linearGradient(colors.glowColors), shape, alpha = ring)
                            .clip(shape)
                            .combinedClickable(
                                // A failed text is a retry button: TalkBack says so instead of a bare "double-tap".
                                onClickLabel = if (failed && !selectionMode) retryLabel else null,
                                role = if (failed && !selectionMode) Role.Button else null,
                                onClick = { if (selectionMode || failed) onRetryOrToggle() },
                                onLongClick = onLongPress,
                            )
                            .padding(horizontal = spacing.bubbleH, vertical = spacing.bubbleV),
                    ) {
                        Column {
                            val quote = entry.quote
                            if (quote != null) {
                                QuoteBlock(
                                    quote = quote,
                                    ink = ink,
                                    onClick = {
                                        when {
                                            selectionMode -> onToggleSelect()
                                            quote.targetKey != null -> onQuoteClick(quote.targetKey)
                                        }
                                    },
                                    modifier = Modifier.padding(bottom = spacing.xs + spacing.xxs),
                                )
                            }
                            val subject = message.subject
                            if (!subject.isNullOrBlank()) {
                                Text(text = rememberPersianText(subject), style = type.bodyStrong.copy(textDirection = directionOf(subject)), color = ink)
                            }
                            if (entry.text.isNotEmpty()) {
                                // Each message runs in its own text's direction, whatever the app's language,
                                // and every line of it the same way (a date under Persian stays on the right).
                                Text(text = body, style = type.body.copy(textDirection = directionOf(entry.text)), color = ink)
                            }
                        }
                    }
                    }
                }
                val previewUrl = remember(entry.text, linkPreview, failed) {
                    if (linkPreview && !failed) Links.first(entry.text) else null
                }
                if (previewUrl != null) {
                    SelectionShield(selectionMode, onToggleSelect, onLongPress) {
                        LinkCard(
                            url = previewUrl,
                            onLongClick = onLongPress,
                            modifier = Modifier.padding(top = spacing.xs),
                            address = message.address,
                            outgoing = outgoing,
                        )
                    }
                }
                if (code != null || entry.chips.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.padding(top = spacing.s),
                        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap, if (outgoing) Alignment.End else Alignment.Start),
                        verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                    ) {
                        if (code != null) {
                            Tag(text = stringResource(R.string.conv_copy_code, code.code), accent = true, glyph = GlyphType.Copy, onClick = { if (selectionMode) onToggleSelect() else onCopyCode(code.code) })
                            Tag(text = stringResource(R.string.conv_not_the_code), onClick = { if (selectionMode) onToggleSelect() else onWrongCode() })
                        }
                        entry.chips.forEach { chip ->
                            Tag(text = chip.label, onClick = { if (selectionMode) onToggleSelect() else onChip(chip) })
                        }
                    }
                }
                if (entry.showMeta) {
                    // Flows: with large text the status drops to its own line whole instead of breaking.
                    FlowRow(
                        Modifier.padding(top = spacing.xs + spacing.xxs, start = spacing.s, end = spacing.s),
                        horizontalArrangement = Arrangement.spacedBy(spacing.xs + spacing.xxs, if (outgoing) Alignment.End else Alignment.Start),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = TimeFormat.clock(message.dateMillis),
                            style = type.caption,
                            color = colors.contentMuted,
                        )
                        if (starred) StarMark(Modifier.semantics { contentDescription = starredLabel }, animate = starArrives)
                        val sim = simMarkers[message.subscriptionId]
                        if (sim != null) {
                            Text(text = "·  $sim", style = type.caption, color = colors.contentMuted)
                        }
                        if (outgoing && statusLabel(message.status) != null) {
                            // A new status rolls up into place; Delivered's check pops in.
                            AnimatedContent(
                                targetState = message.status,
                                transitionSpec = {
                                    (slideInVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { it } + fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)))
                                        .togetherWith(slideOutVertically(EssageMotion.snappy<IntOffset>().orSnap(reduced)) { -it } + fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)))
                                },
                                label = "bubbleStatus",
                            ) { status ->
                                StatusLabel(status, popCheck = liveStatus && !reduced)
                            }
                        }
                        // A text usually goes within a second: Cancel appears only once sending is taking a
                        // while, and at once when it is waiting for service.
                        val onItsWay = outgoing && message.status.isOnItsWay
                        var cancelReady by remember(message.id) {
                            mutableStateOf(message.status == MessageStatus.Waiting || sendingFor(message.dateMillis) >= CANCEL_AFTER_MILLIS)
                        }
                        if (onItsWay && !cancelReady) {
                            LaunchedEffect(message.id, message.status) {
                                if (message.status != MessageStatus.Waiting) delay(CANCEL_AFTER_MILLIS - sendingFor(message.dateMillis))
                                cancelReady = true
                            }
                        }
                        // Folds away on a spring once the text is out, so the thread doesn't lurch by its height.
                        AnimatedVisibility(
                            visible = onItsWay && cancelReady && !selectionMode,
                            // Both ways: folding only its height would hold its width, and the time
                            // and status beside it would jump when it finally went.
                            enter = expandIn(EssageMotion.standard<IntSize>().orSnap(reduced)) +
                                fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)),
                            exit = shrinkOut(EssageMotion.snappy<IntSize>().orSnap(reduced)) +
                                fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)),
                        ) {
                            Tag(
                                text = stringResource(R.string.conv_cancel_sending),
                                glyph = GlyphType.Close,
                                onClick = onCancelSending,
                                selectable = false,
                            )
                        }
                    }
                } else if (starred) {
                    StarMark(
                        Modifier
                            .padding(top = spacing.xs, start = spacing.s, end = spacing.s)
                            .semantics { contentDescription = starredLabel },
                        animate = starArrives,
                    )
                }
            }
        }
    }
    }
}

/** An outgoing bubble's status under it: Delivered in the accent with a check, Not sent in danger. */
@Composable
private fun StatusLabel(status: MessageStatus, popCheck: Boolean) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val text = statusLabel(status) ?: return
    val failed = status == MessageStatus.Failed
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (status == MessageStatus.Delivered) {
            val pop = remember { Animatable(if (popCheck) 0.3f else 1f) }
            LaunchedEffect(Unit) { if (pop.value < 1f) pop.animateTo(1f, EssageMotion.bouncy()) }
            Glyph(
                GlyphType.Check,
                size = 13.dp,
                color = colors.accentText,
                modifier = Modifier.graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                },
            )
        }
        Text(
            text = text,
            style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
            color = when {
                failed -> colors.danger
                status == MessageStatus.Delivered -> colors.accentText
                else -> colors.contentMuted
            },
            // "Not sent" is announced when it happens, not only when the bubble is reached.
            modifier = if (failed) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
        )
    }
}

/** A sending bubble's opacity until the text is out. */
private const val IN_FLIGHT_ALPHA = 0.72f

/** The "Not sent" shake: loose and quick, so a kick dies out in a couple of swings. */
private val FailShake = spring<Float>(dampingRatio = 0.3f, stiffness = 900f)

/** How long a text has been on its way; "Cancel sending" waits for [CANCEL_AFTER_MILLIS] of it. */
private fun sendingFor(sentAtMillis: Long): Long = System.currentTimeMillis() - sentAtMillis

private const val CANCEL_AFTER_MILLIS = 1_500L

/**
 * While messages are being picked, a tap on a card inside the bubble selects the bubble instead
 * of opening the card: a clickable layer over it takes the tap.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SelectionShield(
    selectionMode: Boolean,
    onToggleSelect: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier) {
        content()
        if (selectionMode) {
            Box(
                Modifier
                    .matchParentSize()
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onToggleSelect,
                        onLongClick = onLongPress,
                    ),
            )
        }
    }
}

/** Outgoing fill: mostly electric-to-violet, with only a hint of magenta at the far corner. */
private fun outgoingBrush(start: Color, mid: Color, end: Color): Brush =
    Brush.linearGradient(0f to start, 0.7f to mid, 1f to lerp(mid, end, 0.45f))

/** Corners of a bubble from its place in a run (see [MessageBubble]). Mirrors itself in RTL. */
private fun bubbleShape(outgoing: Boolean, startsRun: Boolean, endsRun: Boolean): RoundedCornerShape {
    val round: Dp = EssageShapes.BubbleRadius
    val join: Dp = EssageShapes.BubbleJoin
    val sideTop = if (startsRun) round else join
    val sideBottom = if (endsRun) 8.dp else join
    return if (outgoing) {
        RoundedCornerShape(topStart = round, topEnd = sideTop, bottomEnd = sideBottom, bottomStart = round)
    } else {
        RoundedCornerShape(topStart = sideTop, topEnd = round, bottomEnd = round, bottomStart = sideBottom)
    }
}


private fun annotate(
    text: String,
    code: OtpMatch?,
    codeStyle: SpanStyle,
    search: String?,
    searchStyle: SpanStyle,
    extractions: List<Extraction>,
    onLink: LinkInteractionListener,
): AnnotatedString = buildAnnotatedString {
    append(text)
    if (search != null) {
        SearchText.ranges(text, search).forEach { addStyle(searchStyle, it.first, it.last + 1) }
    }
    val linkStyle = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))
    val linked = ArrayList<IntRange>()
    Links.find(text).forEach { link ->
        addLink(LinkAnnotation.Url(link.url, linkStyle, onLink), link.start, link.end)
        linked += link.start until link.end
    }
    // What the extractor found beyond plain URLs: bare domains, e-mail addresses, phone numbers.
    extractions.forEach { found ->
        val target = when (found.type) {
            ExtractionType.Url -> found.value
            ExtractionType.Email -> "mailto:" + found.value
            ExtractionType.PhoneNumber -> "tel:" + found.value
            else -> return@forEach
        }
        if (found.start < 0 || found.end > text.length || found.start >= found.end) return@forEach
        if (linked.any { it.first < found.end && found.start <= it.last }) return@forEach
        addLink(LinkAnnotation.Url(target, linkStyle, onLink), found.start, found.end)
        linked += found.start until found.end
    }
    if (code != null && code.start >= 0 && code.end <= text.length && code.start < code.end) {
        addStyle(codeStyle, code.start, code.end)
    }
}


/**
 * The quoted message above a reply: a thin bar, who wrote it, and its first words. Taps jump to
 * the message when it is still in the thread.
 */
@Composable
private fun QuoteBlock(quote: Quote, ink: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val type = EssageTheme.typography
    val spacing = EssageTheme.spacing
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .clip(shape)
            .background(ink.copy(alpha = 0.08f), shape)
            .then(if (quote.targetKey != null) Modifier.clickable(onClickLabel = stringResource(R.string.conv_show_original), onClick = onClick) else Modifier)
            .height(IntrinsicSize.Min)
            .padding(end = spacing.s),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(ink.copy(alpha = 0.55f)),
        )
        Column(Modifier.padding(start = spacing.s, top = spacing.xs, bottom = spacing.xs)) {
            if (quote.author != null) {
                Text(
                    text = quote.author,
                    style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                    color = ink.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = rememberPersianText(quote.text),
                style = type.label.copy(textDirection = directionOf(quote.text)),
                color = ink.copy(alpha = 0.72f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
