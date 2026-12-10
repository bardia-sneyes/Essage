package com.essage.app.attachments

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.core.designsystem.component.Backdrop
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.entrance
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.component.glow
import com.essage.core.designsystem.component.rememberEntrance
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.telephony.OutgoingAttachment

/** What the attachment sheet offers. */
enum class AttachmentSource(@StringRes val label: Int, val icon: AttachIcon) {
    Gallery(R.string.media_source_gallery, AttachIcon.Gallery),
    Camera(R.string.media_source_camera, AttachIcon.Camera),
    Video(R.string.media_source_video, AttachIcon.Video),
    File(R.string.media_file, AttachIcon.File),
    Contact(R.string.media_contact, AttachIcon.Contact),
    Location(R.string.media_source_location, AttachIcon.Location),
    Voice(R.string.media_voice_note, AttachIcon.Mic),
}

// region Sheet

/**
 * The composer's + opens this: a frosted sheet rising on a spring from the bottom edge, its
 * tiles following one after another. A tap outside or Back closes it.
 */
@Composable
fun BoxScope.AttachmentSheet(
    visible: Boolean,
    backdrop: Backdrop?,
    onPick: (AttachmentSource) -> Unit,
    onDismiss: () -> Unit,
) {
    val reduced = EssageTheme.reducedMotion
    val progress = remember { Animatable(if (visible) 1f else 0f) }
    LaunchedEffect(visible) {
        progress.animateTo(if (visible) 1f else 0f, EssageMotion.transition<Float>().orSnap(reduced))
    }
    if (!visible && progress.value == 0f) return
    BackHandler(enabled = visible, onBack = onDismiss)
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
            .background(colors.scrim.copy(alpha = colors.scrim.alpha * 0.6f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
    GlassSurface(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .graphicsLayer {
                translationY = (1f - progress.value) * size.height
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        backdrop = backdrop,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = spacing.sheetPadding, end = spacing.sheetPadding, top = spacing.s, bottom = spacing.sheetBottom),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .background(colors.content.copy(alpha = 0.18f), CircleShape),
            )
            Text(
                text = stringResource(R.string.media_attach),
                style = EssageTheme.typography.title,
                modifier = Modifier.padding(top = spacing.m, bottom = spacing.m),
            )
            val rows = AttachmentSource.entries.chunked(COLUMNS)
            rows.forEachIndexed { row, sources ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = if (row < rows.lastIndex) spacing.s else 0.dp),
                    horizontalArrangement = Arrangement.spacedBy(spacing.s),
                ) {
                    sources.forEachIndexed { column, source ->
                        val appear = rememberEntrance("attach-${source.name}", row * COLUMNS + column, play = visible)
                        SheetTile(
                            source = source,
                            onClick = { onPick(source) },
                            modifier = Modifier
                                .weight(1f)
                                .entrance({ appear.value }, distance = 14.dp, scaleFrom = 0.9f),
                        )
                    }
                    repeat(COLUMNS - sources.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private const val COLUMNS = 4

@Composable
private fun SheetTile(source: AttachmentSource, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberEssageHaptics()
    Column(
        modifier
            .clip(EssageTheme.shapes.m)
            .clickable(role = Role.Button) {
                haptics.tick()
                onClick()
            }
            .padding(vertical = EssageTheme.spacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(EssageTheme.spacing.s),
    ) {
        SheenTile(source.icon, size = 54.dp)
        Text(
            text = stringResource(source.label),
            style = EssageTheme.typography.caption.copy(fontWeight = FontWeight.Medium),
            color = EssageTheme.colors.content,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// endregion

// region Composer

/** A picked voice note, contact card or file in the composer: icon, name, kind, remove corner. */
@Composable
fun ComposerFileChip(attachment: OutgoingAttachment, onRemove: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = attachment.contentType.lowercase()
    val (icon, title, detail) = when {
        type.startsWith("audio/") -> Triple(AttachIcon.Mic, stringResource(R.string.media_voice_note), stringResource(R.string.media_audio))
        type == "text/x-vcard" || type == "text/vcard" ->
            Triple(AttachIcon.Contact, attachment.name?.removeSuffix(".vcf") ?: stringResource(R.string.media_contact), stringResource(R.string.media_contact_card))
        else -> Triple(AttachIcon.File, attachment.name ?: stringResource(R.string.media_file), fileKindLabel(attachment.name, attachment.contentType))
    }
    val removeLabel = stringResource(R.string.media_remove_attachment)
    Box(Modifier.height(72.dp)) {
        Row(
            Modifier
                .height(72.dp)
                .widthIn(min = 150.dp, max = 220.dp)
                .clip(EssageTheme.shapes.m)
                .background(colors.surfaceRaised)
                .border(1.dp, colors.glassBorder, EssageTheme.shapes.m)
                .padding(start = spacing.m, end = spacing.xxl + spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.s + spacing.xxs),
        ) {
            SheenTile(icon, size = 36.dp)
            Column {
                Text(title, style = EssageTheme.typography.label.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = EssageTheme.typography.caption, color = colors.contentMuted, maxLines = 1)
            }
        }
        Box(
            Modifier
                .align(Alignment.TopEnd)
                // The disc is 24dp; the touch target around it is the 48dp minimum, as on picture attachments.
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

/**
 * What the text field turns into while recording: a breathing dot, the time, the live waveform
 * and "Slide to cancel" drifting with the finger ([slide] 0..1 toward the cancel point). A
 * hands-free recording shows a Cancel button instead.
 */
@Composable
fun RecordingBar(recording: VoiceRecording, slide: Float, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val reduced = EssageTheme.reducedMotion
    val breathe = if (reduced) {
        1f
    } else {
        val pulse = rememberInfiniteTransition(label = "recDot")
        pulse.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "recDotAlpha").value
    }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier
            .fillMaxWidth()
            .height(48.dp)
            .padding(horizontal = spacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s + spacing.xxs),
    ) {
        Box(
            Modifier
                .size(9.dp)
                .graphicsLayer { alpha = breathe }
                .background(colors.content, CircleShape),
        )
        Text(
            text = clock(recording.elapsedMillis),
            style = EssageTheme.typography.label.copy(fontFeatureSettings = "tnum", fontWeight = FontWeight.Medium),
        )
        LevelMeter(recording.levels, Modifier.weight(1f).height(24.dp))
        if (recording.locked) {
            Text(
                text = stringResource(R.string.media_cancel),
                style = EssageTheme.typography.label.copy(fontWeight = FontWeight.Medium),
                color = colors.contentMuted,
                modifier = Modifier
                    .clip(EssageTheme.shapes.pill)
                    .clickable(role = Role.Button, onClick = onCancel)
                    .padding(horizontal = spacing.s, vertical = spacing.xs),
            )
        } else {
            Row(
                Modifier.graphicsLayer {
                    val s = slide.coerceIn(0f, 1f)
                    translationX = (if (rtl) 1f else -1f) * s * 36.dp.toPx()
                    alpha = 1f - 0.7f * s
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(GlyphType.Back, size = 14.dp, color = colors.contentMuted)
                Text(stringResource(R.string.media_slide_to_cancel), style = EssageTheme.typography.caption, color = colors.contentMuted, maxLines = 1)
            }
        }
    }
}

/** The live input level as bars, newest at the end of the reading direction. */
@Composable
private fun LevelMeter(levels: List<Float>, modifier: Modifier = Modifier) {
    val ink = EssageTheme.colors.content
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(modifier) {
        val count = VoiceRecorder.MAX_LEVELS
        val gap = 2.dp.toPx()
        val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
        val start = count - levels.size
        for (slot in 0 until count) {
            val level = levels.getOrNull(slot - start) ?: 0f
            val h = (size.height * (0.12f + 0.88f * level)).coerceAtLeast(barWidth)
            val x = (if (rtl) count - 1 - slot else slot) * (barWidth + gap)
            drawRoundRect(
                color = ink.copy(alpha = if (slot < start) 0.15f else 0.35f + 0.65f * level),
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}

/**
 * The microphone in place of Send while there is nothing typed: hold to record, slide toward the
 * start edge to cancel, let go to keep the note. It swells on a spring while recording and its
 * halo follows the voice. A hands-free ([locked]) recording finishes with a tap.
 */
@Composable
fun MicButton(
    recording: VoiceRecording?,
    onStart: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
    onSlide: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val active = recording != null
    val locked = recording?.locked == true
    val swell by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = EssageMotion.bouncy<Float>().orSnap(reduced),
        label = "micSwell",
    )
    val level by animateFloatAsState(
        targetValue = recording?.levels?.lastOrNull() ?: 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "micLevel",
    )
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val brand = Brush.verticalGradient(colors.brandColors)
    val doneLabel = stringResource(R.string.media_done)
    val micLabel = stringResource(if (locked) R.string.media_finish_voice_note else R.string.media_hold_to_record)
    // The gesture below keeps running across recompositions (the whole hold): it must call the latest callbacks.
    val currentOnStart by rememberUpdatedState(onStart)
    val currentOnRelease by rememberUpdatedState(onRelease)
    val currentOnCancel by rememberUpdatedState(onCancel)
    val currentOnSlide by rememberUpdatedState(onSlide)
    val gesture = if (locked) {
        Modifier.clickable(role = Role.Button, onClickLabel = doneLabel) { currentOnRelease() }
    } else {
        Modifier.pointerInput(rtl) {
            val threshold = 96.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                haptics.press()
                currentOnStart()
                var cancelled = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dx = change.position.x - down.position.x
                    val towardStart = if (rtl) dx else -dx
                    currentOnSlide((towardStart / threshold).coerceIn(0f, 1f))
                    change.consume()
                    if (towardStart > threshold) {
                        cancelled = true
                        haptics.threshold()
                        currentOnCancel()
                        break
                    }
                }
                currentOnSlide(0f)
                if (!cancelled) currentOnRelease()
            }
        }
    }
    // The press area is outermost and at least the 48dp touch minimum; the visible disc stays 44dp.
    Box(
        modifier
            .then(gesture)
            .semantics { contentDescription = micLabel }
            .minimumInteractiveComponentSize()
            .size(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (active) {
            // The halo breathes with the input level.
            Box(
                Modifier
                    .size(44.dp)
                    .graphicsLayer {
                        val s = 1.25f + 0.55f * level
                        scaleX = s
                        scaleY = s
                        alpha = 0.16f * swell
                    }
                    .background(colors.content, CircleShape),
            )
        }
        Box(
            Modifier
                .size(44.dp)
                .graphicsLayer {
                    val s = 1f + 0.22f * swell
                    scaleX = s
                    scaleY = s
                }
                .glow(CircleShape, 16.dp, brush = brand, offsetY = 5.dp, alpha = 0.3f * swell)
                .glass(CircleShape, colors)
                .background(brand, CircleShape, alpha = swell.coerceIn(0f, 1f))
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val ink = androidx.compose.ui.graphics.lerp(colors.contentMuted, colors.onAccent, swell.coerceIn(0f, 1f))
            AttachGlyph(if (locked) AttachIcon.Stop else AttachIcon.Mic, size = if (locked) 18.dp else 22.dp, color = ink)
        }
    }
}

// endregion
