package com.essage.app.conversation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.search.SearchText
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ExtractionType
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessageStatus

/**
 * Outgoing: a solid content-colored slab on the right. Incoming: a bordered surface on the left.
 * A detected code is highlighted in the text and offered as a COPY chip underneath.
 * MMS media stacks above the text; group threads name the sender above each incoming run.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun MessageBubble(
    entry: ConversationEntry.Bubble,
    /** "SIM 1" etc. by subscription id; empty on single-SIM phones. */
    simMarkers: Map<Int, String>,
    now: Long,
    /** Briefly outlined in the accent: the message a search hit pointed at. */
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
        background = colors.accent,
        color = colors.onAccent,
        fontFamily = type.mono.fontFamily,
        fontWeight = FontWeight.Bold,
    )
    val match = SpanStyle(background = colors.accent, color = colors.onAccent, fontWeight = FontWeight.Bold)
    val body = remember(message.body, code, codeStyle, highlight, match, entry.extractions) {
        annotate(message.body, code, codeStyle, highlight, match, entry.extractions)
    }
    val reduced = EssageTheme.reducedMotion
    val frame by animateColorAsState(
        targetValue = when {
            flash -> colors.accent
            failed -> colors.danger
            else -> colors.line
        },
        animationSpec = EssageMotion.standard<Color>().orSnap(reduced),
        label = "bubbleFrame",
    )

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = if (entry.showMeta) spacing.m else 2.dp),
        horizontalAlignment = align,
    ) {
        Column(Modifier.fillMaxWidth(0.82f), horizontalAlignment = align) {
            if (entry.sender != null) {
                Text(
                    text = entry.sender.uppercase(),
                    style = type.label,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = spacing.xs),
                )
            }
            val pending = message.pendingDownload
            if (pending != null) {
                PendingMmsBlock(pending = pending, now = now, onDownload = onDownload)
            }
            // A failed message retries from any of its parts.
            val openOrRetry: (Attachment) -> Unit = { if (failed) onRetry() else onOpenAttachment(it) }
            message.attachments.forEach { attachment ->
                if (attachment.isImage) {
                    ImageThumbnail(
                        model = attachment.uri,
                        description = attachment.name ?: "Picture",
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
            val hasText = message.body.isNotEmpty() || !message.subject.isNullOrBlank()
            // A message with nothing to show still gets an empty slab, so it can be long-pressed.
            if (hasText || (pending == null && message.attachments.isEmpty())) {
                Block(
                    modifier = Modifier.combinedClickable(
                        onClick = { if (failed) onRetry() },
                        onLongClick = onLongPress,
                    ),
                    fill = if (outgoing) colors.content else colors.surface,
                    border = frame,
                    borderWidth = if (flash) EssageTheme.stroke.heavy else EssageTheme.stroke.regular,
                    contentPadding = PaddingValues(horizontal = spacing.m, vertical = spacing.s + spacing.xxs),
                ) {
                    Column {
                        val subject = message.subject
                        if (!subject.isNullOrBlank()) {
                            Text(text = subject, style = type.bodyStrong, color = LocalContentColor.current)
                        }
                        if (message.body.isNotEmpty()) {
                            Text(text = body, style = type.body, color = LocalContentColor.current)
                        }
                    }
                }
            }
            if (code != null || entry.chips.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.xs, if (outgoing) Alignment.End else Alignment.Start),
                    verticalArrangement = Arrangement.spacedBy(spacing.xs),
                ) {
                    if (code != null) {
                        Tag(text = "Copy ${code.code}", accent = true, onClick = { onCopyCode(code.code) })
                    }
                    entry.chips.forEach { chip ->
                        Tag(text = chip.label, onClick = { onChip(chip) })
                    }
                }
            }
            if (entry.showMeta) {
                // Flows: with large text the status drops to its own line whole instead of breaking.
                FlowRow(
                    Modifier.padding(top = spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s, if (outgoing) Alignment.End else Alignment.Start),
                ) {
                    Text(
                        text = TimeFormat.clock(message.dateMillis),
                        style = type.caption,
                        color = colors.contentMuted,
                    )
                    val sim = simMarkers[message.subscriptionId]
                    if (sim != null) {
                        Text(text = sim, style = type.caption, color = colors.contentMuted)
                    }
                    val status = if (outgoing) statusLabel(message.status) else null
                    if (status != null) {
                        Text(
                            text = status,
                            style = type.label,
                            color = if (failed) colors.danger else colors.contentMuted,
                        )
                    }
                }
            }
        }
    }
}

private val urlPattern = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"]+""")
private const val TRAILING_PUNCTUATION = ".,;:!?)]}'\""

private fun annotate(
    text: String,
    code: OtpMatch?,
    codeStyle: SpanStyle,
    search: String?,
    searchStyle: SpanStyle,
    extractions: List<Extraction>,
): AnnotatedString = buildAnnotatedString {
    append(text)
    if (search != null) {
        SearchText.ranges(text, search).forEach { addStyle(searchStyle, it.first, it.last + 1) }
    }
    val linkStyle = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))
    val linked = ArrayList<IntRange>()
    urlPattern.findAll(text).forEach { match ->
        val raw = match.value.trimEnd { it in TRAILING_PUNCTUATION }
        if (raw.isEmpty()) return@forEach
        val url = if (raw.startsWith("www.", ignoreCase = true)) "https://$raw" else raw
        val start = match.range.first
        addLink(LinkAnnotation.Url(url, linkStyle), start, start + raw.length)
        linked += start until start + raw.length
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
        addLink(LinkAnnotation.Url(target, linkStyle), found.start, found.end)
        linked += found.start until found.end
    }
    if (code != null && code.start >= 0 && code.end <= text.length && code.start < code.end) {
        addStyle(codeStyle, code.start, code.end)
    }
}

