package com.essage.app.conversation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.res.stringResource
import com.essage.app.util.AppText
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import com.essage.app.R
import com.essage.app.attachments.MediaPart
import com.essage.app.util.ByteSize
import com.essage.core.designsystem.component.Block
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.telephony.Attachment
import com.essage.core.telephony.PendingMms

/** Pictures in a thread are shown at most this wide/high; tiles for other media match the width. */
internal val AttachmentWidth = 220.dp

/**
 * A request that decodes [model] no larger than a [size] square (a thumbnail in a list never needs
 * the original), under its own memory key so that it can't be mistaken for the viewer's full-size
 * bitmap of the same part, and without the crossfade that makes scrolling a list stutter.
 */
@Composable
internal fun rememberThumbnailRequest(model: Any, size: Dp, variant: String): ImageRequest {
    val context = LocalPlatformContext.current
    val px = with(LocalDensity.current) { size.roundToPx() }
    return remember(context, model, px, variant) {
        ImageRequest.Builder(context)
            .data(model)
            .size(px, px)
            .scale(Scale.FILL)
            .memoryCacheKey("$model#$variant$px")
            .crossfade(false)
            .build()
    }
}

/** A received or sent picture: a softly rounded, cropped square on a hairline. */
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
        model = rememberThumbnailRequest(model, size, "thread"),
        contentDescription = description,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(EssageTheme.shapes.l)
            .background(colors.surfaceRaised)
            .border(1.dp, colors.glassBorder, EssageTheme.shapes.l)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    )
}

/**
 * Any part that is not a picture: a playable voice note, a contact chip, a file chip, or for a
 * video a labelled card; tapping a contact card, file or video opens it in another app.
 */
@Composable
internal fun AttachmentTile(
    attachment: Attachment,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    MediaPart(
        attachment = attachment,
        onOpen = onClick,
        onLongClick = onLongClick,
        video = { VideoTile(attachment, onClick, onLongClick) },
    )
}

/** A video: a labelled card that opens in another app. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoTile(
    attachment: Attachment,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val kind = kindLabel(attachment.contentType)
    val openDescription = stringResource(R.string.conv_attachment_open_desc, kind, attachment.name.orEmpty())
    Block(
        modifier = Modifier
            .width(AttachmentWidth)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = openDescription },
        fill = EssageTheme.colors.surfaceRaised,
        contentPadding = PaddingValues(spacing.m),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                Text(
                    text = kind,
                    style = EssageTheme.typography.caption.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
                    color = EssageTheme.colors.onAccent,
                    modifier = Modifier
                        .background(EssageTheme.colors.brand, EssageTheme.shapes.pill)
                        .padding(horizontal = spacing.s, vertical = spacing.xxs),
                )
                Text(
                    text = stringResource(R.string.conv_open),
                    style = EssageTheme.typography.label,
                    color = EssageTheme.colors.contentMuted,
                    modifier = Modifier.weight(1f),
                )
                Glyph(GlyphType.Share, size = 16.dp, color = EssageTheme.colors.contentMuted)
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
        fill = colors.incoming,
        border = colors.glassBorder,
        shape = EssageTheme.shapes.l,
        contentPadding = PaddingValues(spacing.cardPadding),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
                Glyph(GlyphType.Image, size = 18.dp, color = colors.contentMuted)
                Text(
                    text = stringResource(R.string.conv_picture_message_size, ByteSize.format(pending.sizeBytes)),
                    style = EssageTheme.typography.label,
                )
            }
            when {
                expired -> Text(
                    text = stringResource(R.string.conv_mms_expired),
                    style = EssageTheme.typography.caption,
                    color = colors.danger,
                )
                pending.downloading -> {
                    Text(
                        text = stringResource(R.string.conv_downloading),
                        style = EssageTheme.typography.caption,
                        color = colors.contentMuted,
                    )
                    LoadingBar()
                }
                else -> EssageButton(
                    text = stringResource(R.string.conv_download),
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
    val removeLabel = stringResource(R.string.conv_remove_attachment)
    Box(Modifier.size(72.dp)) {
        if (isVideo) {
            Box(
                Modifier
                    .size(72.dp)
                    .clip(EssageTheme.shapes.m)
                    .background(colors.surfaceRaised)
                    .border(1.dp, colors.glassBorder, EssageTheme.shapes.m),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.conv_kind_video), style = EssageTheme.typography.label)
            }
        } else {
            AsyncImage(
                model = rememberThumbnailRequest(model, 72.dp, "composer"),
                contentDescription = stringResource(R.string.conv_picked_picture),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(EssageTheme.shapes.m)
                    .background(colors.surfaceRaised)
                    .border(1.dp, colors.glassBorder, EssageTheme.shapes.m),
            )
        }
        // The corner disc is 24dp; the touch target around it is the 48dp minimum.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .minimumInteractiveComponentSize()
                .size(24.dp)
                .background(Color(0xCC0A0A0B), CircleShape)
                .border(1.dp, Color(0x33FFFFFF), CircleShape)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = removeLabel, onClick = onRemove)
                .semantics { contentDescription = removeLabel },
            contentAlignment = Alignment.Center,
        ) {
            Glyph(GlyphType.Close, size = 14.dp, color = Color.White)
        }
    }
}

internal fun kindLabel(contentType: String): String {
    val type = contentType.lowercase()
    return when {
        type.startsWith("image/") -> AppText.get(R.string.conv_kind_image)
        type.startsWith("video/") -> AppText.get(R.string.conv_kind_video)
        type.startsWith("audio/") -> AppText.get(R.string.conv_kind_audio)
        type == "text/x-vcard" || type == "text/vcard" -> AppText.get(R.string.conv_kind_contact)
        type == "text/x-vcalendar" || type == "text/calendar" -> AppText.get(R.string.conv_kind_event)
        else -> AppText.get(R.string.conv_kind_file)
    }
}

/** The size in bytes of a shared file as its provider reports it, or null when it doesn't. Blocks: call off the main thread. */
internal fun sharedFileSize(resolver: android.content.ContentResolver, uri: android.net.Uri): Long? =
    try {
        resolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }
    } catch (e: SecurityException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
