package com.essage.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.gradientBorder
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics

/*
 * Grouped cards, the pattern of the inbox's pinned block carried to every list screen: rows on
 * one softly rounded card, hairlines between them starting under the text.
 */

/**
 * Where a [CardRow]'s text starts when it has a 34dp leading tile: card padding + tile + gap.
 * Anything set under that text (chips, a preview) starts here too.
 */
val CardRowTextStart: Dp = 16.dp + 34.dp + 12.dp

/** Corner radius of grouped cards, the same as the inbox's pinned block. */
val CardRadius: Dp = 24.dp

/** Fill of a grouped card: a faint white lift on the dark canvas, plain white on the light one. */
@Composable
fun cardFill(): Color = EssageTheme.colors.let { if (it.isDark) Color(0x0FFFFFFF) else it.surface }

/** A rounded card holding rows (see [CardRow]) or free content. */
@Composable
fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CardRadius))
            .background(cardFill()),
        content = content,
    )
}

/** A small muted label introducing a card, e.g. "One-time codes", like the inbox's "Pinned". */
@Composable
fun CardLabel(
    text: String,
    modifier: Modifier = Modifier,
    glyph: GlyphType? = null,
    trailing: String? = null,
) {
    val colors = EssageTheme.colors
    val style = EssageTheme.typography.label.copy(
        fontFamily = EssageTheme.typography.fonts.semiBold,
        fontWeight = FontWeight.SemiBold,
    )
    Row(
        modifier
            .fillMaxWidth()
            .padding(start = EssageTheme.spacing.xs, end = EssageTheme.spacing.xs, top = EssageTheme.spacing.l, bottom = EssageTheme.spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (glyph != null) Glyph(glyph, size = 14.dp, color = colors.contentMuted)
        Text(
            text = text,
            style = style,
            color = colors.contentMuted,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (trailing != null) Text(trailing, style = EssageTheme.typography.caption, color = colors.contentMuted)
    }
}

/**
 * A rounded tile holding a glyph, like a Linear sidebar icon: a soft gray sheen with a bright
 * top edge. [hue] (0..1) shifts its lightness a touch so a column of them doesn't read as one
 * block. [danger] tints it a muted red, for the rare row that is about a failure.
 */
@Composable
fun IconTile(
    glyph: GlyphType,
    modifier: Modifier = Modifier,
    hue: Float = 0f,
    danger: Boolean = false,
    size: Dp = 34.dp,
) {
    IconTile(modifier = modifier, hue = hue, danger = danger, size = size) { glyphSize, tint ->
        Glyph(glyph, size = glyphSize, color = tint)
    }
}

/** [IconTile] around any icon; [icon] gets the size and tint to draw it at. */
@Composable
fun IconTile(
    modifier: Modifier = Modifier,
    hue: Float = 0f,
    danger: Boolean = false,
    size: Dp = 34.dp,
    icon: @Composable (size: Dp, tint: Color) -> Unit,
) {
    val colors = EssageTheme.colors
    val shape = RoundedCornerShape(size * 0.3f)
    val shift = (hue.coerceIn(0f, 1f) - 0.5f) * 0.12f
    val (top, bottom) = if (colors.isDark) {
        lerp(Color(0xFF34363C), Color(0xFF4A4D53), 0.5f + shift * 4f) to Color(0xFF1C1D21)
    } else {
        Color.White to lerp(Color(0xFFE8E9EC), Color(0xFFD9DBDF), 0.5f + shift * 4f)
    }
    val fill = if (danger) {
        Brush.linearGradient(listOf(colors.danger.copy(alpha = 0.22f), colors.danger.copy(alpha = 0.12f)))
    } else {
        Brush.verticalGradient(listOf(top, bottom))
    }
    Box(
        modifier
            .size(size)
            .background(fill, shape)
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.glassBorder)), shape),
        contentAlignment = Alignment.Center,
    ) {
        icon(size * 0.56f, if (danger) colors.danger else colors.content)
    }
}

/** The "goes somewhere" mark at the end of a row; follows the reading direction. */
@Composable
fun Chevron(modifier: Modifier = Modifier) {
    Glyph(
        GlyphType.Back,
        size = 18.dp,
        color = EssageTheme.colors.contentMuted,
        modifier = modifier.graphicsLayer { rotationZ = 180f },
    )
}

/**
 * One row of a [GroupCard]: an optional [leading] (an [IconTile], an avatar), a title, an optional
 * muted subtitle and an optional [trailing] (a switch, a chevron). [divider] draws the hairline
 * above it, inset under the text. Rows without [onClick] are not focusable.
 *
 * A clickable row is one accessibility node (its texts merged) announced as a [role] (a button
 * unless told otherwise), with [onClickLabel] and [onLongClickLabel] saying what a tap and a long
 * press do. A row with a switch passes [checked] and [onCheckedChange] and puts a switch in
 * [trailing]: the whole row is then the switch (Role.Switch), and the trailing one only draws it,
 * so a screen reader sees one control. [enabled] is whether the row can be toggled.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    role: Role = Role.Button,
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    divider: Boolean = false,
    /** Where the hairline starts: under the text, past the leading element. */
    dividerInset: Dp = if (leading != null) CardRowTextStart else EssageTheme.spacing.cardPadding,
    titleColor: Color = Color.Unspecified,
    subtitleColor: Color = EssageTheme.colors.contentMuted,
    subtitleMaxLines: Int = Int.MAX_VALUE,
) {
    val spacing = EssageTheme.spacing
    val cardPadding = spacing.cardPadding
    val line = EssageTheme.colors.lineSubtle
    val toggles = checked != null && onCheckedChange != null
    val haptics = rememberEssageHaptics()
    val clickable = when {
        checked != null && onCheckedChange != null -> Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            onValueChange = {
                haptics.tick()
                onCheckedChange(it)
            },
        )
        onClick != null -> Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
            onClickLabel = onClickLabel,
            onLongClickLabel = onLongClickLabel,
            role = role,
        )
        else -> Modifier
    }
    Row(
        modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                if (divider) {
                    val start = dividerInset.toPx()
                    val end = cardPadding.toPx()
                    val rtl = layoutDirection == LayoutDirection.Rtl
                    val x1 = if (rtl) end else start
                    val x2 = if (rtl) size.width - start else size.width - end
                    drawLine(line, Offset(x1, 0f), Offset(x2, 0f), 1.dp.toPx())
                }
            }
            .then(clickable)
            .heightIn(min = 56.dp)
            .padding(horizontal = spacing.cardPadding, vertical = spacing.rowV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = EssageTheme.typography.bodyStrong.copy(
                    fontFamily = EssageTheme.typography.fonts.medium,
                    fontWeight = FontWeight.Medium,
                ),
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = EssageTheme.typography.caption.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = subtitleColor,
                    maxLines = subtitleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            // The row itself is the switch, so the drawn one is left out of the accessibility tree.
            if (toggles) Box(Modifier.clearAndSetSemantics { }) { trailing() } else trailing()
        }
    }
}

/**
 * A short notice on a faint gray lift with a bright top edge: a glyph, a sentence and an optional [action] (a button).
 * For things the user should fix, such as a missing permission.
 */
@Composable
fun NoticeCard(
    text: String,
    modifier: Modifier = Modifier,
    glyph: GlyphType = GlyphType.Sparkle,
    action: (@Composable () -> Unit)? = null,
) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.content.copy(alpha = if (colors.isDark) 0.05f else 0.035f))
            .gradientBorder(1.dp, Brush.verticalGradient(listOf(colors.glassHighlight, colors.line)), shape)
            .padding(spacing.cardPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            Glyph(glyph, size = 20.dp, color = colors.accentText)
            Text(
                text = text,
                style = EssageTheme.typography.body.copy(fontSize = 15.sp, lineHeight = 21.sp),
                color = colors.content,
                modifier = Modifier.weight(1f),
            )
        }
        action?.invoke()
    }
}
