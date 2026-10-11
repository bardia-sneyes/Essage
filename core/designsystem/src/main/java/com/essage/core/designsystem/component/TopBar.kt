package com.essage.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.theme.EssageTheme

/** A large tight-tracked title with actions on the right. Sits under the status bar (edge to edge). */
@Composable
fun EssageTopBar(
    title: String,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = spacing.l + spacing.xxs, end = spacing.l, top = spacing.m, bottom = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = EssageTheme.typography.headline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        actions()
    }
}

/**
 * A bar that floats over scrolling content. Transparent at rest; as [collapse] goes 0 -> 1 (the
 * large title scrolling away) it frosts into glass with a hairline, and the compact [title]
 * glides in, centered. [collapse] is read in the draw phase only.
 */
@Composable
fun GlassTopBar(
    title: String,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val spacing = EssageTheme.spacing
    val line = EssageTheme.colors.lineSubtle
    Box(modifier.fillMaxWidth()) {
        GlassSurface(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer { alpha = collapse().coerceIn(0f, 1f) }
                .drawBehind {
                    drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
                },
            shape = RectangleShape,
            backdrop = backdrop,
            border = false,
        ) {}
        Box(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 60.dp)
                .padding(horizontal = spacing.m),
        ) {
            Row(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                navigation?.invoke()
                Spacer(Modifier.weight(1f))
                actions()
            }
            Text(
                text = title,
                style = EssageTheme.typography.bodyStrong.copy(fontSize = EssageTheme.typography.bodyStrong.fontSize * 1.06f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer {
                        val c = ((collapse() - 0.55f) / 0.45f).coerceIn(0f, 1f)
                        alpha = c
                        translationY = (1f - c) * 10.dp.toPx()
                    },
            )
        }
    }
}

/**
 * The large title that scrolls with content and hands over to a [GlassTopBar]: it shrinks a
 * little toward its leading edge and fades as [collapse] grows, a soft parallax. [subtitle] is a
 * muted line under it.
 */
@Composable
fun LargeTitle(
    title: String,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val spacing = EssageTheme.spacing
    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                val c = collapse().coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(0f, 1f)
                val s = 1f - 0.12f * c
                scaleX = s
                scaleY = s
                alpha = 1f - c
                translationY = c * 12.dp.toPx()
            }
            .padding(horizontal = spacing.l + spacing.xxs),
    ) {
        Text(
            text = title,
            style = EssageTheme.typography.display,
            maxLines = 1,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Spacer(Modifier.height(spacing.xxs))
            Text(subtitle, style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
        }
    }
}

/**
 * Section header, e.g. "Type", in small muted text. [index] adds a quiet leading number;
 * [trailing] is a note flush right, such as a count.
 */
@Composable
fun SectionHeader(
    index: Int?,
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = spacing.m, bottom = spacing.s),
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text(
                text = index.toString().padStart(2, '0'),
                style = EssageTheme.typography.label,
                color = colors.accentText,
            )
        }
        Text(
            text = title,
            style = EssageTheme.typography.label.copy(fontFamily = EssageTheme.typography.fonts.semiBold),
            color = colors.contentMuted,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (trailing != null) {
            Text(
                text = trailing,
                style = EssageTheme.typography.caption,
                color = colors.contentMuted,
            )
        }
    }
}
