package com.essage.app.inbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.IntSize
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberPersianText
import com.essage.core.designsystem.theme.withPersianFont
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.selected
import com.essage.app.conversation.SelectionCheck
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.conversation.Quotes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedElement
import com.essage.app.ui.SharedKeys
import com.essage.app.util.TimeFormat
import com.essage.core.intelligence.ReactionParser
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.SwipeAction
import com.essage.core.designsystem.component.SwipeActionsBox
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * Thread rows with swipe actions, shared by the inbox and the archive. [startAction] is revealed
 * by swiping toward the end edge (right in LTR), [endAction] by swiping toward the start.
 *
 * [grouped] sets the rows on one rounded card (the pinned block). [entranceIndex] gives a row
 * its place in the first-load stagger, or null for no entrance (see [rememberEntrance]).
 *
 * While [selection] is active a tap (or a hold) picks the row instead, and it doesn't swipe.
 */
internal fun LazyListScope.threadRows(
    items: List<InboxItem>,
    now: Long,
    reduced: Boolean,
    onOpen: (InboxItem) -> Unit,
    onLongPress: (InboxItem) -> Unit,
    startAction: (InboxItem) -> SwipeAction?,
    endAction: (InboxItem) -> SwipeAction?,
    grouped: Boolean = false,
    entranceIndex: (InboxItem, Int) -> Int? = { _, _ -> null },
    /** Rows whose avatar and name fly into the conversation (see [SharedElement]). */
    shared: (InboxItem) -> Boolean = { true },
    /** Marks spam threads "Likely spam"; off in the Spam section, where every row is. */
    spamTag: Boolean = true,
    selection: RowSelection? = null,
) {
    val selecting = selection?.selection?.active == true
    itemsIndexed(
        items = items,
        key = { _, item -> item.threadId },
        contentType = { _, _ -> "thread" },
    ) { index, item ->
        val colors = EssageTheme.colors
        val divider = colors.lineSubtle
        val cardEdge = EssageTheme.spacing.cardPadding
        val stagger = entranceIndex(item, index)
        val appear = rememberEntrance(item.threadId, stagger ?: 0, play = stagger != null)
        val shape: Shape? = if (grouped) groupShape(index, items.size) else null
        Box(
            // New threads fade in, reordered ones (a fresh message) spring to their new slot.
            Modifier
                .essageItem(this, reduced)
                .entrance({ appear.value })
                .then(
                    if (shape != null) {
                        Modifier
                            .padding(horizontal = EssageTheme.spacing.gutter)
                            .clip(shape)
                            .background(if (colors.isDark) Color(0x0FFFFFFF) else colors.surface)
                            .drawWithContent {
                                drawContent()
                                if (index > 0) {
                                    // A hairline between card rows, starting under the text like iOS.
                                    val start = PinnedTextStart.toPx()
                                    val end = cardEdge.toPx()
                                    val rtl = layoutDirection == LayoutDirection.Rtl
                                    val x1 = if (rtl) end else start
                                    val x2 = if (rtl) size.width - start else size.width - end
                                    drawLine(divider, Offset(x1, 0f), Offset(x2, 0f), 1.dp.toPx())
                                }
                            }
                    } else {
                        Modifier
                    },
                ),
        ) {
            SwipeActionsBox(
                startAction = if (selecting) null else startAction(item),
                endAction = if (selecting) null else endAction(item),
                contentBackground = if (shape != null) colors.surfaceRaised else colors.background,
            ) {
                ConversationRow(
                    item = item,
                    now = now,
                    onClick = { if (selecting) selection.onToggle(item) else onOpen(item) },
                    onLongClick = { if (selecting) selection.onToggle(item) else onLongPress(item) },
                    inset = shape != null,
                    shared = shared(item),
                    spamTag = spamTag,
                    selecting = selecting,
                    selected = selecting && item.threadId in selection.selection,
                    held = selection?.held == item.threadId,
                    checkDelay = selection?.distance(item.threadId) ?: 0,
                )
            }
        }
    }
}

/** Where a pinned row's text starts on its card: card padding + 52dp avatar + gap. */
private val PinnedTextStart = 16.dp + 52.dp + 14.dp

private val GroupRadius = 24.dp
private val JoinRadius = 0.dp

private fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) GroupRadius else JoinRadius
    val bottom = if (index == count - 1) GroupRadius else JoinRadius
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** A small muted label introducing a block of rows, e.g. Pinned. */
internal fun LazyListScope.listLabel(key: String, text: String, glyph: GlyphType? = null) {
    item(key = key, contentType = "label") {
        Row(
            Modifier
                .essageItem(this, EssageTheme.reducedMotion)
                .padding(
                    start = EssageTheme.spacing.textInset,
                    end = EssageTheme.spacing.gutter,
                    top = EssageTheme.spacing.l,
                    bottom = EssageTheme.spacing.s,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (glyph != null) Glyph(glyph, size = 14.dp, color = EssageTheme.colors.contentMuted)
            Text(
                text = text,
                style = EssageTheme.typography.label.copy(
                    fontFamily = EssageTheme.typography.fonts.semiBold,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = EssageTheme.colors.contentMuted,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationRow(
    item: InboxItem,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** Sits on a card (pinned): card padding instead of the screen's text inset. */
    inset: Boolean = false,
    /** The avatar and name fly into the conversation when it opens. */
    shared: Boolean = true,
    spamTag: Boolean = true,
    /** Threads are being picked: the row carries a check, filled when [selected]. */
    selecting: Boolean = false,
    selected: Boolean = false,
    /** Its menu is open: the row stays lit and stands out a little. */
    held: Boolean = false,
    /** Steps the check waits before coming in (see [RowSelection.distance]). */
    checkDelay: Int = 0,
) {
    val reduced = EssageTheme.reducedMotion
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    val conversation = item.conversation
    val unread = conversation.unreadCount > 0
    val showSpamTag = spamTag && item.isSpam
    val mutedLabel = stringResource(R.string.inbox_muted)
    val pinnedLabel = stringResource(R.string.inbox_pinned)
    val draftPrefix = stringResource(R.string.inbox_draft_label)
    val attachmentLabel = stringResource(R.string.inbox_attachment)
    val pickLabel = stringResource(if (selected) R.string.inbox_deselect else R.string.inbox_select)
    val lit by animateFloatAsState(if (selected || held) 1f else 0f, EssageMotion.standard<Float>().orSnap(reduced), label = "rowLit")
    val lift by animateFloatAsState(if (held) 1f else 0f, EssageMotion.expressive<Float>().orSnap(reduced), label = "rowLift")
    val picked by animateFloatAsState(if (selected) 1f else 0f, EssageMotion.bouncy<Float>().orSnap(reduced), label = "rowPicked")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = 1f + 0.02f * lift
                scaleX = s
                scaleY = s
            }
            .drawBehind {
                if (lit <= 0f) return@drawBehind
                // Clear of the screen's edge, and of the neighbours' highlights.
                val side = 8.dp.toPx()
                val gap = 1.dp.toPx()
                drawRoundRect(
                    color = colors.content,
                    topLeft = Offset(side, gap),
                    size = Size(size.width - side * 2, size.height - gap * 2),
                    cornerRadius = CornerRadius(18.dp.toPx()),
                    alpha = 0.07f * lit.coerceIn(0f, 1f),
                )
            }
            .combinedClickable(
                onClickLabel = if (selecting) pickLabel else stringResource(R.string.inbox_open),
                onLongClickLabel = if (selecting) null else stringResource(R.string.inbox_more_actions),
                onClick = onClick,
                onLongClick = {
                    haptics.longPress()
                    onLongClick()
                },
            )
            .semantics { if (selecting) this.selected = selected }
            .padding(horizontal = if (inset) spacing.cardPadding else spacing.textInset, vertical = spacing.rowV),
        horizontalArrangement = Arrangement.spacedBy(spacing.m + spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // One slot, so the gap the check brings along grows in with it.
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowCheck(selecting, selected, checkDelay)
            Box(
                // Picked, the avatar gives way a little to the check.
                Modifier.graphicsLayer {
                    val s = 1f - 0.08f * picked
                    scaleX = s
                    scaleY = s
                },
            ) {
                SharedElement(SharedKeys.monogram(conversation.threadId), enabled = shared) { flying ->
                    if (conversation.isGroup) {
                        GroupMonogram(count = conversation.recipients.size, accent = unread, size = 52.dp, modifier = flying)
                    } else {
                        SenderAvatar(name = conversation.title, brand = conversation.brand, accent = unread, size = 52.dp, modifier = flying)
                    }
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s - spacing.xxs),
            ) {
                // The box takes the free width; the title inside keeps its own size, so the
                // shared bounds that fly into the conversation header hug the text.
                Box(Modifier.weight(1f)) {
                    SharedBounds(SharedKeys.title(conversation.threadId), enabled = shared) { flying ->
                        Text(
                            text = rememberPersianText(conversation.title),
                            // A bare number ("+44 7700...") must not be reordered in a right-to-left UI.
                            style = (if (unread) type.bodyStrong else type.bodyStrong.copy(fontFamily = type.fonts.medium, fontWeight = FontWeight.Medium))
                                .copy(textDirection = TextDirection.ContentOrLtr),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = flying,
                        )
                    }
                }
                if (item.isMuted) {
                    Glyph(
                        type = GlyphType.Mute,
                        size = 15.dp,
                        color = colors.contentMuted,
                        modifier = Modifier.semantics { contentDescription = mutedLabel },
                    )
                }
                if (item.isPinned) {
                    Glyph(
                        type = GlyphType.Pin,
                        size = 15.dp,
                        color = colors.contentMuted,
                        modifier = Modifier.semantics { contentDescription = pinnedLabel },
                    )
                }
                Text(
                    text = TimeFormat.conversationTime(item.sortMillis, now),
                    style = if (unread) type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold) else type.caption,
                    color = if (unread) colors.accentText else colors.contentMuted,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val draft = item.draft
                val draftLabel = SpanStyle(
                    color = colors.content,
                    fontFamily = type.fonts.semiBold,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    // A draft stands in for the last message; an MMS with only a picture has no text to preview.
                    text = if (draft != null) {
                        remember(draft, draftLabel, draftPrefix, type.fonts.persian) {
                            draftPreview(draft, draftLabel, draftPrefix).withPersianFont(type.fonts.persian)
                        }
                    } else {
                        remember(conversation.snippet, attachmentLabel, type.fonts.persian) {
                            AnnotatedString(threadPreview(conversation.snippet).ifBlank { attachmentLabel }).withPersianFont(type.fonts.persian)
                        }
                    },
                    style = type.bodySmall,
                    color = if (unread) colors.content.copy(alpha = 0.86f) else colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                UnreadBadge(conversation.unreadCount)
            }
            if (item.code != null || showSpamTag) {
                Spacer(Modifier.height(spacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.chipGap), verticalAlignment = Alignment.CenterVertically) {
                    if (item.code != null) CodePill(item.code)
                    if (showSpamTag) Tag(text = stringResource(R.string.inbox_likely_spam), danger = true, glyph = GlyphType.Block)
                }
            }
        }
    }
}

/**
 * The check in front of a row while threads are picked. It pushes the row aside as it springs in,
 * [delaySteps] after the first, so the checks spread down and up the list from where selecting
 * began; they all leave together. A row scrolled into view later has its check already.
 */
@Composable
private fun RowCheck(selecting: Boolean, selected: Boolean, delaySteps: Int) {
    val reduced = EssageTheme.reducedMotion
    val shown = remember { Animatable(if (selecting) 1f else 0f) }
    LaunchedEffect(selecting) {
        if (selecting && shown.value < 1f && !reduced) delay(CHECK_STEP_MILLIS * delaySteps.coerceAtMost(CHECK_STEPS))
        val spec = if (selecting) EssageMotion.expressive<Float>() else EssageMotion.standard<Float>()
        shown.animateTo(if (selecting) 1f else 0f, spec.orSnap(reduced))
    }
    val present by remember { derivedStateOf { shown.value > 0f } }
    if (!selecting && !present) return
    SelectionCheck(
        selected = selected,
        modifier = Modifier
            .layout { measurable, constraints ->
                val check = measurable.measure(constraints)
                val width = (check.width * shown.value.coerceAtLeast(0f)).roundToInt()
                layout(width, check.height) { check.placeRelative(width - check.width, 0) }
            }
            .graphicsLayer {
                val p = shown.value
                alpha = p.coerceIn(0f, 1f)
                val s = 0.4f + 0.6f * p
                scaleX = s
                scaleY = s
            }
            .padding(end = EssageTheme.spacing.m),
    )
}

/** Between one row's check and the next one's, and how many rows take part in the wave. */
private const val CHECK_STEP_MILLIS = 26L
private const val CHECK_STEPS = 12

/** The row's unread count: read, it shrinks away and the preview eases into its room. */
@Composable
private fun RowScope.UnreadBadge(count: Int) {
    val reduced = EssageTheme.reducedMotion
    // The last count stays on it while it leaves.
    val shown = remember { mutableIntStateOf(count) }
    if (count > 0) shown.intValue = count
    AnimatedVisibility(
        visible = count > 0,
        enter = fadeIn(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleIn(EssageMotion.bouncy<Float>().orSnap(reduced), initialScale = 0.4f) +
            expandHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced), clip = false),
        exit = fadeOut(EssageMotion.snappy<Float>().orSnap(reduced)) +
            scaleOut(EssageMotion.snappy<Float>().orSnap(reduced), targetScale = 0.4f) +
            shrinkHorizontally(EssageMotion.standard<IntSize>().orSnap(reduced), clip = false),
    ) {
        Counter(shown.intValue, Modifier.padding(start = EssageTheme.spacing.s))
    }
}

/** A thread's latest message in one line: a reply without its quote, a reaction in words. */
internal fun threadPreview(snippet: String): String {
    val text = Quotes.parse(snippet)?.reply ?: snippet
    return ReactionParser.preview(text) ?: text
}

/** "Draft: <text>" with the label ([prefix]) emphasized; line breaks fold into spaces for the one-line preview. */
internal fun draftPreview(draft: String, label: SpanStyle, prefix: String): AnnotatedString = buildAnnotatedString {
    withStyle(label) { append(prefix) }
    append(' ')
    append(draft.trim().replace(Regex("\\s+"), " "))
}

/** The code found in a thread's latest message, as a small gradient-edged pill. */
@Composable
private fun CodePill(code: String) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = EssageTheme.shapes.pill
    Row(
        Modifier
            .clip(shape)
            .background(colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.09f))
            .padding(start = spacing.s + spacing.xxs, end = spacing.m, top = spacing.xs + 1.dp, bottom = spacing.xs + 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(colors.brand, CircleShape),
        )
        Text(
            text = code,
            style = EssageTheme.typography.mono.copy(
                fontFamily = EssageTheme.typography.fonts.semiBold,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = EssageTheme.typography.mono.letterSpacing,
            ),
            color = colors.accentText,
        )
    }
}
