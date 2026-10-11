package com.essage.app.conversation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Direction
import com.essage.core.telephony.MessageStatus

/**
 * Outgoing: a solid content-colored slab on the right. Incoming: a bordered surface on the left.
 * A detected code is highlighted in the text and offered as a COPY chip underneath.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MessageBubble(
    entry: ConversationEntry.Bubble,
    onLongPress: () -> Unit,
    onRetry: () -> Unit,
    onCopyCode: (String) -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val message = entry.message
    val outgoing = message.direction == Direction.Outgoing
    val failed = message.status == MessageStatus.Failed
    val align = if (outgoing) Alignment.End else Alignment.Start
    val code = entry.code

    val highlight = SpanStyle(
        background = colors.accent,
        color = colors.onAccent,
        fontFamily = type.mono.fontFamily,
        fontWeight = FontWeight.Bold,
    )
    val body = remember(message.body, code, highlight) { annotate(message.body, code, highlight) }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = if (entry.showMeta) spacing.m else 2.dp),
        horizontalAlignment = align,
    ) {
        Column(Modifier.fillMaxWidth(0.82f), horizontalAlignment = align) {
            Block(
                modifier = Modifier.combinedClickable(
                    onClick = { if (failed) onRetry() },
                    onLongClick = onLongPress,
                ),
                fill = if (outgoing) colors.content else colors.surface,
                border = if (failed) colors.danger else colors.line,
                contentPadding = PaddingValues(horizontal = spacing.m, vertical = spacing.s + spacing.xxs),
            ) {
                Text(text = body, style = type.body, color = LocalContentColor.current)
            }
            if (code != null) {
                Tag(
                    text = "Copy ${code.code}",
                    accent = true,
                    onClick = { onCopyCode(code.code) },
                    modifier = Modifier.padding(top = spacing.xs),
                )
            }
            if (entry.showMeta) {
                Row(
                    Modifier.padding(top = spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s),
                ) {
                    Text(
                        text = TimeFormat.clock(message.dateMillis),
                        style = type.caption,
                        color = colors.contentMuted,
                    )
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

private fun annotate(text: String, code: OtpMatch?, highlight: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(text)
    urlPattern.findAll(text).forEach { match ->
        val raw = match.value.trimEnd { it in TRAILING_PUNCTUATION }
        if (raw.isEmpty()) return@forEach
        val url = if (raw.startsWith("www.", ignoreCase = true)) "https://$raw" else raw
        val start = match.range.first
        addLink(
            LinkAnnotation.Url(
                url,
                TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline)),
            ),
            start,
            start + raw.length,
        )
    }
    if (code != null && code.start >= 0 && code.end <= text.length && code.start < code.end) {
        addStyle(highlight, code.start, code.end)
    }
}

