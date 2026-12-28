package com.essage.core.designsystem.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * A small pill. Glass by default; [selected] fills it with the content color (a chosen filter;
 * leave it null for a plain action chip);
 * [accent] fills it with the brand gradient (an extracted code, the primary chip); [danger]
 * tints it (likely spam). Selection crossfades on a spring. [glyph] or [mark] leads the text.
 */
@Composable
fun Tag(
    text: String,
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    accent: Boolean = false,
    /** A quiet warning: danger ink on a faint danger tint. */
    danger: Boolean = false,
    glyph: GlyphType? = null,
    /** In place of [glyph], any small mark; gets the ink to draw it in. */
    mark: (@Composable (Color) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    /**
     * Whether a click chooses this tag (a filter, a segment): it is then announced as a tab with
     * its [selected] state. False for a plain action chip, which is announced as a button. A tag
     * given a [selected] state is selectable unless told otherwise.
     */
    selectable: Boolean = selected != null,
    /**
     * In place of the tag's own selection fill: the part of the tag a sliding fill covers right
     * now, as a span of x in the tag's own pixels (null: none of it). A row of tags passes one
     * indicator here so a single fill glides from tag to tag; the text turns where the fill lies
     * under it. Read as the tag draws, so the slide recomposes nothing. The span is in the pill's
     * own pixels: see [onPillSized].
     */
    selectionSpan: (() -> ClosedFloatingPointRange<Float>?)? = null,
    /**
     * The pill's own size as laid out. Its touch target may be larger (at least 48dp) and
     * centers it: a row that draws a fill around its tags places that fill with this.
     */
    onPillSized: ((IntSize) -> Unit)? = null,
    /** A changed [text] or [glyph] rolls over and the pill eases to its new width. */
    rolls: Boolean = false,
) {
    val chosen = selected == true
    val colors = EssageTheme.colors
    val reduced = EssageTheme.reducedMotion
    val haptics = rememberEssageHaptics()
    val shape = EssageTheme.shapes.pill
    val selection by animateFloatAsState(
        targetValue = if (chosen) 1f else 0f,
        animationSpec = EssageMotion.snappy<Float>().orSnap(reduced),
        label = "tagSelection",
    )
    val ink by animateColorAsState(
        targetValue = when {
            chosen -> colors.background
            accent -> colors.onAccent
            danger -> colors.danger
            else -> colors.content
        },
        animationSpec = EssageMotion.snappy<Color>().orSnap(reduced),
        label = "tagInk",
    )
    // Outermost, so the touch target (at least 48dp) wraps the pill without changing how it looks.
    val touch = when {
        onClick == null -> Modifier
        selectable -> Modifier
            .selectable(selected = chosen, role = Role.Tab) {
                haptics.tick()
                onClick()
            }
            .minimumInteractiveComponentSize()
        else -> Modifier
            .clickable(role = Role.Button) {
                haptics.tick()
                onClick()
            }
            .minimumInteractiveComponentSize()
    }
    val face = when {
        accent -> Modifier
            .background(colors.brand, shape)
            .border(1.dp, TopSheen, shape)
        danger -> Modifier
            .background(colors.danger.copy(alpha = 0.12f), shape)
            .border(1.dp, colors.danger.copy(alpha = 0.35f), shape)
        // A sliding fill must cover the glass edge, so the tag draws that edge itself, beneath it.
        selectionSpan != null -> Modifier.glass(shape, colors, border = false)
        else -> Modifier.glass(shape, colors)
    }
    val fill = colors.content
    val edge = Brush.verticalGradient(0f to colors.glassHighlight, 0.45f to colors.glassBorder, 1f to colors.glassBorder)
    // Where the pill and its text are laid out, so the text can find the fill's span over itself.
    val pillAt = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(
        modifier = modifier
            .then(touch)
            .then(face)
            .onPlaced { pillAt[0] = it }
            .then(if (onPillSized != null) Modifier.onSizeChanged(onPillSized) else Modifier)
            .drawWithCache {
                // A hair past the pill's edge, so no seam shows against a fill drawn around it.
                val grow = 1f
                val pill = Path().apply {
                    addRoundRect(RoundRect(-grow, -grow, size.width + grow, size.height + grow, CornerRadius(size.height / 2 + grow)))
                }
                onDrawBehind {
                    if (selectionSpan != null) {
                        val stroke = 1.dp.toPx()
                        drawRoundRect(
                            edge,
                            topLeft = Offset(stroke / 2, stroke / 2),
                            size = Size(size.width - stroke, size.height - stroke),
                            cornerRadius = CornerRadius((size.height - stroke) / 2),
                            style = Stroke(stroke),
                        )
                        val span = selectionSpan() ?: return@onDrawBehind
                        clipPath(pill) {
                            drawRoundRect(
                                fill,
                                topLeft = Offset(span.start, 0f),
                                size = Size(span.endInclusive - span.start, size.height),
                                cornerRadius = CornerRadius(size.height / 2),
                            )
                        }
                    } else if (selection > 0f) {
                        drawRoundRect(fill, alpha = selection, cornerRadius = CornerRadius(size.height / 2))
                    }
                }
            }
            .clip(shape)
            .defaultMinSize(minHeight = 32.dp)
            .padding(horizontal = EssageTheme.spacing.chipH, vertical = EssageTheme.spacing.chipV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (glyph != null && !rolls) Glyph(glyph, size = 15.dp, color = ink)
        mark?.invoke(ink)
        val style = EssageTheme.typography.label.copy(
            fontFamily = if (chosen || accent) EssageTheme.typography.fonts.semiBold else EssageTheme.typography.fonts.medium,
            fontWeight = if (chosen || accent) FontWeight.SemiBold else FontWeight.Medium,
        )
        if (selectionSpan != null) {
            val plain = colors.content
            val over = colors.background
            val textAt = remember { arrayOfNulls<LayoutCoordinates>(1) }
            // The fill's span over the text, in the text's own pixels.
            fun DrawScope.spanHere(): ClosedFloatingPointRange<Float>? {
                val span = selectionSpan() ?: return null
                val pill = pillAt[0]?.takeIf { it.isAttached } ?: return null
                val here = textAt[0]?.takeIf { it.isAttached } ?: return null
                val x = pill.localPositionOf(here, Offset.Zero).x
                return (span.start - x).coerceIn(0f, size.width)..(span.endInclusive - x).coerceIn(0f, size.width)
            }
            // The text twice: its own color outside the fill, the selected color within it.
            Box(Modifier.onPlaced { textAt[0] = it }) {
                BasicText(
                    text = text,
                    style = style,
                    maxLines = 1,
                    color = { plain },
                    modifier = Modifier.drawWithContent {
                        val span = spanHere()
                        if (span == null) {
                            drawContent()
                        } else {
                            clipRect(span.start, 0f, span.endInclusive, size.height, ClipOp.Difference) { this@drawWithContent.drawContent() }
                        }
                    },
                )
                BasicText(
                    text = text,
                    style = style,
                    maxLines = 1,
                    color = { over },
                    modifier = Modifier
                        .clearAndSetSemantics {}
                        .drawWithContent {
                            val span = spanHere() ?: return@drawWithContent
                            clipRect(span.start, 0f, span.endInclusive, size.height) { this@drawWithContent.drawContent() }
                        },
                )
            }
        } else if (rolls) {
            AnimatedContent(
                targetState = text to glyph,
                contentAlignment = Alignment.Center,
                transitionSpec = { roll(up = true, reduced = reduced) },
                label = "tagRoll",
            ) { (line, mark) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mark != null) Glyph(mark, size = 15.dp, color = ink)
                    Text(text = line, style = style, color = ink, maxLines = 1, softWrap = false)
                }
            }
        } else {
            Text(text = text, style = style, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A small gradient count pill, e.g. unread messages. Caps at 99+. A changed count rolls over. */
@Composable
fun Counter(
    count: Int,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
) {
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.pill
    val face = if (accent) Modifier.background(colors.brand, shape) else Modifier.background(colors.surfaceRaised, shape)
    val reduced = EssageTheme.reducedMotion
    AnimatedContent(
        targetState = count.coerceAtMost(100),
        contentAlignment = Alignment.Center,
        transitionSpec = { roll(up = targetState > initialState, reduced = reduced) },
        label = "count",
        modifier = modifier
            .then(face)
            .clip(shape)
            .defaultMinSize(minWidth = 20.dp)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) { shown ->
        Text(
            text = localDigits(if (shown > 99) "99+" else shown.toString()),
            style = EssageTheme.typography.caption.copy(
                fontFamily = EssageTheme.typography.fonts.semiBold,
                fontWeight = FontWeight.SemiBold,
            ),
            color = if (accent) colors.onAccent else colors.content,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The [Counter] of a round button: smaller, and the same size whatever the text size, as the button
 * is. Says nothing to a screen reader; the button's label does.
 */
@Composable
internal fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.pill
    val reduced = EssageTheme.reducedMotion
    val fontSize = with(LocalDensity.current) { 10.5.dp.toSp() }
    AnimatedContent(
        targetState = count.coerceAtMost(100),
        contentAlignment = Alignment.Center,
        transitionSpec = { roll(up = targetState > initialState, reduced = reduced) },
        label = "badge",
        modifier = modifier
            .clearAndSetSemantics {}
            .background(colors.brand, shape)
            .clip(shape)
            .height(17.dp)
            .defaultMinSize(minWidth = 17.dp)
            .padding(horizontal = 4.5.dp),
    ) { shown ->
        Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
            Text(
                text = localDigits(if (shown > 99) "99+" else shown.toString()),
                style = EssageTheme.typography.caption.copy(
                    fontFamily = EssageTheme.typography.fonts.semiBold,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = fontSize,
                    lineHeight = fontSize,
                    letterSpacing = 0.sp,
                ),
                color = colors.onAccent,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
