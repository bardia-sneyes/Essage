package com.essage.app.conversation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.essage.app.util.ByteSize
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.PendingMms

/** Pictures in a thread are shown at most this wide/high; tiles for other media match the width. */
internal val AttachmentWidth = 220.dp

/** A received or sent picture: a hard-framed, cropped square. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImageThumbnail(
    model: Any,
    description: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = AttachmentWidth,
) {
    val colors = EssageTheme.colors
    AsyncImage(
        model = model,
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .background(colors.surfaceRaised)
            .border(EssageTheme.stroke.regular, colors.line)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    )
}

/** Video, audio, contact card or anything else: a labelled slab that opens in another app. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AttachmentTile(
    attachment: Attachment,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val kind = kindLabel(attachment.contentType)
    Block(
        modifier = Modifier
            .width(AttachmentWidth)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = "$kind ${attachment.name.orEmpty()}, open" },
        fill = EssageTheme.colors.surfaceRaised,
        contentPadding = PaddingValues(spacing.m),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                Text(
                    text = kind,
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.onAccent,
                    modifier = Modifier
                        .background(EssageTheme.colors.accent)
                        .padding(horizontal = spacing.s, vertical = spacing.xxs),
                )
                Text(
                    text = "OPEN",
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.contentMuted,
                    modifier = Modifier.weight(1f),
                )
                Glyph(GlyphType.Send, size = 16.dp)
            }
            Text(
                text = attachment.name ?: attachment.contentType,
                style = EssageTheme.typography.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** An MMS still on the carrier's server: its size and a way to fetch it. */
@Composable
internal fun PendingMmsBlock(
    pending: PendingMms,
    now: Long,
    onDownload: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val expiresAt = pending.expiresAtMillis
    val expired = expiresAt != null && expiresAt < now
    Block(
        modifier = Modifier.width(AttachmentWidth),
        fill = colors.surface,
        border = if (expired) colors.lineSubtle else colors.line,
        contentPadding = PaddingValues(spacing.m),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            Text(
                text = "MMS · ${ByteSize.format(pending.sizeBytes)}",
                style = EssageTheme.typography.label,
            )
            when {
                expired -> Text(
                    text = "EXPIRED",
                    style = EssageTheme.typography.label,
                    color = colors.danger,
                )
                pending.downloading -> {
                    Text(
                        text = "DOWNLOADING…",
                        style = EssageTheme.typography.label,
                        color = colors.contentMuted,
                    )
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.accentText,
                        trackColor = colors.lineSubtle,
                        strokeCap = StrokeCap.Butt,
                    )
                }
                else -> EssageButton(
                    text = "Download",
                    onClick = onDownload,
                    style = EssageButtonStyle.Accent,
                )
            }
        }
    }
}

/** A picked picture or video in the composer, with a remove corner. */
@Composable
internal fun ComposerAttachment(
    model: Any,
    isVideo: Boolean,
    onRemove: () -> Unit,
) {
    val colors = EssageTheme.colors
    Box(Modifier.size(72.dp)) {
        if (isVideo) {
            Box(
                Modifier
                    .size(72.dp)
                    .background(colors.surfaceRaised)
                    .border(EssageTheme.stroke.regular, colors.line),
                contentAlignment = Alignment.Center,
            ) {
                Text("VIDEO", style = EssageTheme.typography.label)
            }
        } else {
            AsyncImage(
                model = model,
                contentDescription = "Picked picture",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .background(colors.surfaceRaised)
                    .border(EssageTheme.stroke.regular, colors.line),
            )
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(28.dp)
                .background(colors.content)
                .clickable(onClick = onRemove)
                .semantics { contentDescription = "Remove attachment" },
            contentAlignment = Alignment.Center,
        ) {
            Glyph(GlyphType.Close, size = 16.dp, color = colors.background)
        }
    }
}

internal fun kindLabel(contentType: String): String {
    val type = contentType.lowercase()
    return when {
        type.startsWith("image/") -> "IMAGE"
        type.startsWith("video/") -> "VIDEO"
        type.startsWith("audio/") -> "AUDIO"
        type == "text/x-vcard" || type == "text/vcard" -> "CONTACT"
        type == "text/x-vcalendar" || type == "text/calendar" -> "EVENT"
        else -> "FILE"
    }
}
