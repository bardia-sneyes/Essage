package com.essage.app.attachments

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.util.ByteSize
import com.essage.app.util.factLine
import com.essage.app.util.ltr
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.telephony.Attachment
import java.util.Locale
import kotlin.math.abs

/** Width of media cards in a thread; the same as pictures (AttachmentWidth). */
private val PartWidth = 220.dp

/** The raised hairline card every non-picture part sits on. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PartCard(
    description: String,
    onClick: (() -> Unit)?,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Things inside the card that its own click would otherwise hide from TalkBack. */
    actions: List<CustomAccessibilityAction> = emptyList(),
    content: @Composable () -> Unit,
) {
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.l
    Box(
        modifier
            .width(PartWidth)
            .clip(shape)
            .background(Brush.verticalGradient(listOf(colors.surfaceRaised, lerp(colors.surfaceRaised, colors.background, 0.35f))))
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.glassBorder)), shape)
            .combinedClickable(onClick = { onClick?.invoke() }, onLongClick = onLongClick)
            .semantics {
                contentDescription = description
                if (actions.isNotEmpty()) customActions = actions
            },
    ) {
        content()
    }
}

/** A small rounded tile with a gray sheen, like the settings icon tiles, holding an [AttachIcon]. */
@Composable
fun SheenTile(icon: AttachIcon, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(size * 0.3f)
    val (top, bottom) = if (colors.isDark) Color(0xFF3E4046) to Color(0xFF1C1D21) else Color.White to Color(0xFFDDDFE3)
    Box(
        modifier
            .size(size)
            .background(Brush.verticalGradient(listOf(top, bottom)), shape)
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.glassBorder)), shape),
        contentAlignment = Alignment.Center,
    ) {
        AttachGlyph(icon, size = size * 0.54f, color = colors.content)
    }
}

/**
 * Any non-picture part of an MMS: a playable voice note, a contact card, a video tile or a file
 * chip. [onOpen] hands the part to another app (ACTION_VIEW through the FileProvider).
 */
@Composable
fun MediaPart(
    attachment: Attachment,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    video: @Composable () -> Unit,
) {
    when {
        attachment.isAudio -> AudioPart(attachment, onLongClick)
        attachment.isContactCard -> ContactPart(attachment, onOpen, onLongClick)
        attachment.isVideo -> video()
        else -> FilePart(attachment, onOpen, onLongClick)
    }
}

// region Audio

@Composable
private fun AudioPart(attachment: Attachment, onLongClick: () -> Unit) {
    val media = LocalAttachmentMedia.current
    val playback = media.playback.value?.takeIf { it.uri == attachment.uri }
    val known by produceState<Long?>(null, media, attachment.uri) { value = media.durationOf(attachment.uri) }
    AudioBubble(
        playing = playback?.playing == true,
        progress = playback?.progress ?: 0f,
        positionMillis = playback?.positionMillis,
        durationMillis = playback?.durationMillis?.takeIf { it > 0 } ?: known,
        seed = attachment.uri,
        onToggle = { media.toggle(attachment.uri) },
        onSeek = { media.seek(attachment.uri, it) },
        onLongClick = onLongClick,
    )
}

/** A voice note: play/pause, a waveform that fills as it plays (tap to seek), and the time. */
@Composable
fun AudioBubble(
    playing: Boolean,
    progress: Float,
    positionMillis: Long?,
    durationMillis: Long?,
    seed: String,
    onToggle: () -> Unit,
    onSeek: (Float) -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val bars = remember(seed) { waveform(seed, 30) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The tap handler below outlives recompositions: it must call the latest onSeek.
    val currentOnSeek by rememberUpdatedState(onSeek)
    PartCard(description = stringResource(if (playing) R.string.media_voice_note_pause else R.string.media_voice_note_play), onClick = onToggle, onLongClick = onLongClick) {
        Row(
            Modifier.padding(spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s + spacing.xxs),
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(Brush.verticalGradient(colors.brandColors), CircleShape)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                AttachGlyph(if (playing) AttachIcon.Pause else AttachIcon.Play, size = 18.dp, color = colors.onAccent)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                val played = colors.content
                val rest = colors.content.copy(alpha = 0.28f)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(26.dp)
                        .pointerInput(rtl) {
                            detectTapGestures { offset ->
                                val fraction = offset.x / size.width
                                currentOnSeek(if (rtl) 1f - fraction else fraction)
                            }
                        },
                ) {
                    val gap = 2.dp.toPx()
                    val barWidth = (size.width - gap * (bars.size - 1)) / bars.size
                    bars.forEachIndexed { index, level ->
                        val h = (size.height * (0.18f + 0.82f * level)).coerceAtLeast(barWidth)
                        val slot = if (rtl) bars.size - 1 - index else index
                        val x = slot * (barWidth + gap)
                        val done = (index + 0.5f) / bars.size <= progress
                        drawRoundRect(
                            color = if (done) played else rest,
                            topLeft = Offset(x, (size.height - h) / 2f),
                            size = Size(barWidth, h),
                            cornerRadius = CornerRadius(barWidth / 2f),
                        )
                    }
                }
                val time = when {
                    positionMillis != null && (playing || positionMillis > 0) -> clock(positionMillis)
                    durationMillis != null -> clock(durationMillis)
                    else -> stringResource(R.string.media_voice_note)
                }
                Text(text = time, style = EssageTheme.typography.caption.copy(fontFeatureSettings = "tnum"), color = colors.contentMuted)
            }
        }
    }
}

/** "0:07", "1:42", in the digits of the app's language. */
internal fun clock(millis: Long): String {
    val seconds = (millis.coerceAtLeast(0L) + 500) / 1000
    return localDigits("%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60))
}

/** A stable made-up waveform for a part we don't decode: same note, same shape. */
internal fun waveform(seed: String, count: Int): List<Float> {
    var h = seed.hashCode().toLong() and 0xFFFFFFFFL
    return List(count) { index ->
        h = (h * 1103515245L + 12345L) and 0x7FFFFFFFL
        val noise = (h % 1000) / 1000f
        // Speech-like: louder in the middle, softer at the edges.
        val envelope = 1f - abs(index - count / 2f) / (count / 1.4f)
        (0.25f + 0.75f * noise * envelope.coerceIn(0.2f, 1f)).coerceIn(0f, 1f)
    }
}

// endregion

// region Contact

@Composable
private fun ContactPart(attachment: Attachment, onOpen: () -> Unit, onLongClick: () -> Unit) {
    val media = LocalAttachmentMedia.current
    val card by produceState<ContactCard?>(null, media, attachment.uri) {
        value = media.contactCard(attachment.uri)
    }
    val context = LocalContext.current
    val fallback = attachment.name?.removeSuffix(".vcf")?.removeSuffix(".VCF")?.takeIf { it.isNotBlank() } ?: stringResource(R.string.media_contact)
    val shown = card
    ContactChip(
        name = shown?.name ?: fallback,
        number = shown?.phones?.firstOrNull(),
        more = (shown?.phones?.size ?: 0) - 1,
        onOpen = onOpen,
        onAdd = if (shown != null) {
            {
                if (!ContactReader.addToContacts(context, shown)) {
                    Log.w("ContactPart", "No contacts app")
                    Toast.makeText(context, R.string.media_contact_no_app, Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            null
        },
        onLongClick = onLongClick,
    )
}

/** A shared contact: monogram, name and number, and "Add to contacts". */
@Composable
fun ContactChip(
    name: String,
    number: String?,
    more: Int,
    onOpen: () -> Unit,
    onAdd: (() -> Unit)?,
    onLongClick: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val addLabel = stringResource(R.string.media_add_to_contacts)
    // The card is one clickable for TalkBack, so "Add to contacts" is also offered as an action of it.
    val actions = if (onAdd != null) {
        listOf(
            CustomAccessibilityAction(addLabel) {
                onAdd()
                true
            },
        )
    } else {
        emptyList()
    }
    PartCard(
        description = stringResource(R.string.media_contact_description, name, number.orEmpty()),
        onClick = onOpen,
        onLongClick = onLongClick,
        actions = actions,
    ) {
        Column(Modifier.padding(spacing.m), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
                Monogram(name = name, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = name,
                        style = type.bodyStrong,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detail = when {
                        number == null -> stringResource(R.string.media_contact_card)
                        more > 0 -> "${ltr(number)}  +${localDigits(more)}"
                        else -> ltr(number)
                    }
                    Text(text = detail, style = type.caption, color = colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (onAdd != null) {
                Tag(text = addLabel, glyph = GlyphType.Plus, onClick = onAdd)
            }
        }
    }
}

// endregion

// region File

@Composable
private fun FilePart(attachment: Attachment, onOpen: () -> Unit, onLongClick: () -> Unit) {
    val media = LocalAttachmentMedia.current
    val size by produceState<Long?>(null, media, attachment.uri) { value = media.sizeOf(attachment.uri) }
    FileChip(
        name = attachment.name ?: stringResource(R.string.media_attachment),
        kind = fileKindLabel(attachment.name, attachment.contentType),
        sizeBytes = size,
        onOpen = onOpen,
        onLongClick = onLongClick,
    )
}

/** Any other file (a PDF, a document): its name, type and size; tap opens it in another app. */
@Composable
fun FileChip(
    name: String,
    kind: String,
    sizeBytes: Long?,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    PartCard(description = stringResource(R.string.media_file_description, name), onClick = onOpen, onLongClick = onLongClick) {
        Row(
            Modifier.padding(spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            SheenTile(AttachIcon.File, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = EssageTheme.typography.label.copy(fontWeight = FontWeight.Medium),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = factLine(kind, sizeBytes?.let(ByteSize::format)),
                    style = EssageTheme.typography.caption,
                    color = colors.contentMuted,
                )
            }
            Glyph(GlyphType.Share, size = 16.dp, color = colors.contentMuted)
        }
    }
}

/** [fileKind] with the generic words in the app's language. */
@Composable
internal fun fileKindLabel(name: String?, contentType: String): String =
    fileKind(name, contentType, file = stringResource(R.string.media_file), text = stringResource(R.string.media_text_kind))

/** "PDF", "DOCX", [file]: the extension when there is one, else the type's subtype. */
internal fun fileKind(name: String?, contentType: String, file: String, text: String): String {
    val ext = name?.substringAfterLast('.', "")?.takeIf { it.length in 1..5 && it.all(Char::isLetterOrDigit) }
    if (ext != null) return ext.uppercase()
    return when (val subtype = contentType.substringAfter('/').substringBefore(';').lowercase()) {
        "pdf" -> "PDF"
        "plain" -> text
        "", "octet-stream" -> file
        else -> subtype.substringAfterLast('.').substringAfterLast('-').take(6).uppercase()
    }
}

// endregion

// region Location

/** A location card for a message carrying a map link (see [LocationText]); nothing otherwise. */
@Composable
fun LocationPart(body: String, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val location = remember(body) { LocationText.parse(body) } ?: return
    val uriHandler = LocalUriHandler.current
    LocationCard(
        location = location,
        onOpen = {
            try {
                uriHandler.openUri(location.mapsUrl)
            } catch (e: IllegalArgumentException) {
                Log.w("LocationPart", "No app for maps", e)
            }
        },
        onLongClick = onLongClick,
        modifier = modifier,
    )
}

/** A monochrome stand-in for a map: soft streets, a pin with rings, the coordinates. */
@Composable
fun LocationCard(location: SharedLocation, onOpen: () -> Unit, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    PartCard(description = stringResource(R.string.media_location_description, location.label), onClick = onOpen, onLongClick = onLongClick, modifier = modifier) {
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(112.dp),
                contentAlignment = Alignment.Center,
            ) {
                MapSketch(seed = location.label)
                Box(
                    Modifier
                        .size(38.dp)
                        .background(Brush.verticalGradient(colors.brandColors), CircleShape)
                        .border(1.dp, colors.glassHighlight, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    AttachGlyph(AttachIcon.Pin, size = 20.dp, color = colors.onAccent)
                }
            }
            Row(
                Modifier.padding(horizontal = spacing.m, vertical = spacing.s + spacing.xxs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.media_shared_location), style = EssageTheme.typography.label.copy(fontWeight = FontWeight.Medium))
                    Text(
                        text = ltr(location.label),
                        style = EssageTheme.typography.caption.copy(fontFeatureSettings = "tnum"),
                        color = colors.contentMuted,
                    )
                }
                Text(stringResource(R.string.media_open), style = EssageTheme.typography.caption, color = colors.contentMuted)
            }
        }
    }
}

@Composable
private fun MapSketch(seed: String) {
    val colors = EssageTheme.colors
    val lines = colors.content.copy(alpha = if (colors.isDark) 0.07f else 0.06f)
    val roads = colors.content.copy(alpha = if (colors.isDark) 0.16f else 0.13f)
    val ring = colors.content.copy(alpha = 0.10f)
    val tilt = remember(seed) { (seed.hashCode() % 7) / 7f }
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .background(Brush.radialGradient(listOf(colors.content.copy(alpha = 0.06f), Color.Transparent))),
    ) {
        val step = 18.dp.toPx()
        var x = -step * tilt
        while (x < size.width) {
            drawLine(lines, Offset(x, 0f), Offset(x + step, size.height), 1.dp.toPx())
            x += step
        }
        var y = step / 2
        while (y < size.height) {
            drawLine(lines, Offset(0f, y), Offset(size.width, y - step * tilt), 1.dp.toPx())
            y += step
        }
        val road = Stroke(width = 5.dp.toPx())
        drawPath(
            Path().apply {
                moveTo(0f, size.height * 0.72f)
                cubicTo(size.width * 0.3f, size.height * (0.5f + tilt * 0.2f), size.width * 0.6f, size.height * 0.95f, size.width, size.height * 0.55f)
            },
            roads,
            style = road,
        )
        drawPath(
            Path().apply {
                moveTo(size.width * (0.25f + tilt * 0.2f), 0f)
                cubicTo(size.width * 0.45f, size.height * 0.4f, size.width * 0.35f, size.height * 0.7f, size.width * 0.6f, size.height)
            },
            roads,
            style = Stroke(width = 3.dp.toPx()),
        )
        val center = Offset(size.width / 2, size.height / 2)
        drawCircle(ring, 34.dp.toPx(), center)
        drawCircle(ring, 52.dp.toPx(), center, style = Stroke(1.dp.toPx()))
    }
}

// endregion
