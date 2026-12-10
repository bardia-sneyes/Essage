package com.essage.core.designsystem.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberEssageHaptics

/**
 * A small pill. Glass by default; [selected] fills it with the content color (a chosen filter;
 * leave it null for a plain action chip);
 * [accent] fills it with the brand gradient (an extracted code, the primary chip); [danger]
 * tints it (likely spam). Selection crossfades on a spring. [glyph] leads the text.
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
    onClick: (() -> Unit)? = null,
    /**
     * Whether a click chooses this tag (a filter, a segment): it is then announced as a tab with
     * its [selected] state. False for a plain action chip, which is announced as a button. A tag
     * given a [selected] state is selectable unless told otherwise.
     */
    selectable: Boolean = selected != null,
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
        else -> Modifier.glass(shape, colors)
    }
    val fill = colors.content
    Row(
        modifier = modifier
            .then(touch)
            .then(face)
            .drawBehind {
                if (selection > 0f) {
                    drawRoundRect(fill, alpha = selection, cornerRadius = CornerRadius(size.height / 2))
                }
            }
            .clip(shape)
            .defaultMinSize(minHeight = 32.dp)
            .padding(horizontal = EssageTheme.spacing.chipH, vertical = EssageTheme.spacing.chipV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (glyph != null) Glyph(glyph, size = 15.dp, color = ink)
        Text(
            text = text,
            style = EssageTheme.typography.label.copy(
                fontFamily = if (chosen || accent) EssageTheme.typography.fonts.semiBold else EssageTheme.typography.fonts.medium,
                fontWeight = if (chosen || accent) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = ink,
            maxLines = 1,
        )
    }
}

/** A small gradient count pill, e.g. unread messages. Caps at 99+. */
@Composable
fun Counter(
    count: Int,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
) {
    val colors = EssageTheme.colors
    val shape = EssageTheme.shapes.pill
    val face = if (accent) Modifier.background(colors.brand, shape) else Modifier.background(colors.surfaceRaised, shape)
    Text(
        text = if (count > 99) "99+" else count.toString(),
        style = EssageTheme.typography.caption.copy(
            fontFamily = EssageTheme.typography.fonts.semiBold,
            fontWeight = FontWeight.SemiBold,
        ),
        color = if (accent) colors.onAccent else colors.content,
        modifier = modifier
            .then(face)
            .defaultMinSize(minWidth = 20.dp)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}
