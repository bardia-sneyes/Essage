package com.essage.app.agents

import com.essage.core.designsystem.theme.withPersianFont
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.core.agents.Markdown
import com.essage.core.agents.Markdown.Block
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme

/**
 * An agent's reply as formatted text: headings, lists, quotes, tables and code blocks with a
 * Copy button, drawn in [ink] on whatever bubble holds it. [streaming] ends it with a blinking
 * caret while the reply is still being written.
 */
@Composable
fun AgentMarkdown(
    text: String,
    ink: Color,
    modifier: Modifier = Modifier,
    streaming: Boolean = false,
    onCopy: (String) -> Unit = {},
) {
    val blocks = remember(text) { Markdown.parse(text) }
    val spacing = EssageTheme.spacing
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.s)) {
        blocks.forEachIndexed { index, block ->
            val last = index == blocks.lastIndex
            MarkdownBlock(block, ink, caret = streaming && last, onCopy = onCopy)
        }
        // A paragraph or list item carries the caret inline; anything else gets it below.
        if (streaming && blocks.lastOrNull().let { it !is Block.Paragraph && it !is Block.ListItem }) Caret(ink)
    }
}

@Composable
private fun MarkdownBlock(block: Block, ink: Color, caret: Boolean, onCopy: (String) -> Unit) {
    val type = EssageTheme.typography
    val spacing = EssageTheme.spacing
    when (block) {
        is Block.Paragraph -> RichText(block.spans, type.body, ink, caret = caret)
        is Block.Heading -> RichText(
            block.spans,
            when (block.level) {
                1 -> type.title
                2 -> type.bodyStrong.copy(fontSize = type.title.fontSize * 0.9f)
                else -> type.bodyStrong
            },
            ink,
            modifier = Modifier.padding(top = if (block.level <= 2) spacing.xs else 0.dp),
        )
        is Block.Code -> CodeCard(block, ink, onCopy)
        is Block.ListItem -> Row(
            Modifier.padding(start = (block.depth * 16).dp),
            horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            val markerStyle = type.body.copy(fontFeatureSettings = "tnum")
            when (block.checked) {
                null -> Text(
                    text = block.marker,
                    style = markerStyle,
                    color = ink.copy(alpha = 0.6f),
                    modifier = Modifier.widthIn(min = if (block.ordered) 20.dp else 10.dp),
                )
                else -> TaskBox(checked = block.checked == true, ink = ink, modifier = Modifier.padding(top = 3.dp))
            }
            RichText(block.spans, type.body, ink, caret = caret, modifier = Modifier.weight(1f))
        }
        is Block.Quote -> Row(Modifier.height(IntrinsicSize.Min)) {
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(2.dp))
                    .background(ink.copy(alpha = 0.28f)),
            )
            Spacer(Modifier.width(spacing.m))
            Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                block.blocks.forEach { MarkdownBlock(it, ink.copy(alpha = 0.78f), caret = false, onCopy = onCopy) }
            }
        }
        is Block.Table -> TableBlock(block, ink)
        Block.Rule -> Box(
            Modifier
                .fillMaxWidth()
                .padding(vertical = spacing.xs)
                .height(1.dp)
                .background(ink.copy(alpha = 0.16f)),
        )
    }
}

/** Spans as one text: bold, italic, strike, inline code on a faint chip, tappable links. */
@Composable
private fun RichText(
    spans: List<Markdown.Span>,
    style: TextStyle,
    ink: Color,
    modifier: Modifier = Modifier,
    caret: Boolean = false,
) {
    val type = EssageTheme.typography
    val codeBackground = ink.copy(alpha = 0.1f)
    val link = TextLinkStyles(style = SpanStyle(textDecoration = TextDecoration.Underline))
    val blink = if (caret) caretAlpha() else 0f
    val text = remember(spans, ink, codeBackground, caret, blink) {
        buildAnnotatedString {
            spans.forEach { span ->
                val spanStyle = SpanStyle(
                    fontWeight = if (span.bold) FontWeight.SemiBold else null,
                    fontFamily = when {
                        span.code -> FontFamily.Monospace
                        span.bold -> type.fonts.semiBold
                        else -> null
                    },
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    textDecoration = if (span.strike) TextDecoration.LineThrough else null,
                    background = if (span.code) codeBackground else Color.Unspecified,
                    fontSize = if (span.code) style.fontSize * 0.9f else androidx.compose.ui.unit.TextUnit.Unspecified,
                )
                val url = span.link
                if (url != null) {
                    withLink(LinkAnnotation.Url(url, link)) { withStyle(spanStyle) { append(span.text) } }
                } else {
                    withStyle(spanStyle) { append(if (span.code) " ${span.text} " else span.text) }
                }
            }
            if (caret) withStyle(SpanStyle(color = ink.copy(alpha = blink))) { append(" ▍") }
        }
    }
    // Each reply runs in its own text's direction: Persian right to left in an English UI too.
    val directed = if (style.textDirection == TextDirection.Unspecified) style.copy(textDirection = TextDirection.Content) else style
    val persian = EssageTheme.typography.fonts.persian
    Text(text = remember(text, persian) { text.withPersianFont(persian) }, style = directed, color = ink, modifier = modifier)
}

/** A fenced code block: a darker inset card, the language on top with Copy, the code scrolling sideways. */
@Composable
private fun CodeCard(block: Block.Code, ink: Color, onCopy: (String) -> Unit) {
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ink.copy(alpha = 0.07f))
            .border(1.dp, ink.copy(alpha = 0.1f), shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = spacing.m, end = spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = block.language.ifBlank { stringResource(R.string.agent_code_label) },
                style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                color = ink.copy(alpha = 0.6f),
                modifier = Modifier.weight(1f),
            )
            GlyphButton(
                type = GlyphType.Copy,
                label = stringResource(R.string.agent_copy_code),
                onClick = { onCopy(block.code) },
                bordered = false,
                size = 36.dp,
            )
        }
        SelectionContainer {
            Text(
                text = block.code,
                style = type.mono.copy(fontFamily = FontFamily.Monospace, fontSize = type.body.fontSize * 0.82f, lineHeight = type.body.lineHeight * 0.92f),
                color = ink,
                softWrap = false,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(start = spacing.m, end = spacing.m, bottom = spacing.m),
            )
        }
    }
}

@Composable
private fun TableBlock(block: Block.Table, ink: Color) {
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val shape = RoundedCornerShape(12.dp)
    val columns = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0)
    Box(
        Modifier
            .clip(shape)
            .border(1.dp, ink.copy(alpha = 0.14f), shape)
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            (listOf(block.header) + block.rows).forEachIndexed { r, row ->
                Row(
                    Modifier
                        .then(if (r == 0) Modifier.background(ink.copy(alpha = 0.07f)) else Modifier),
                ) {
                    for (c in 0 until columns) {
                        val cell = row.getOrNull(c).orEmpty()
                        RichText(
                            spans = cell,
                            style = if (r == 0) type.label.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold) else type.label,
                            ink = ink,
                            modifier = Modifier
                                .widthIn(min = 64.dp, max = 220.dp)
                                .padding(horizontal = spacing.m, vertical = spacing.s),
                        )
                    }
                }
                if (r < block.rows.size) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 1.dp, max = 1.dp)
                            .background(ink.copy(alpha = 0.1f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskBox(checked: Boolean, ink: Color, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        modifier
            .size(16.dp)
            .clip(shape)
            .then(if (checked) Modifier.background(ink) else Modifier.border(1.5.dp, ink.copy(alpha = 0.5f), shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Glyph(GlyphType.Check, size = 12.dp, color = if (ink.luminanceOf() > 0.5f) Color.Black else Color.White)
    }
}

private fun Color.luminanceOf(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

@Composable
private fun caretAlpha(): Float {
    if (EssageTheme.reducedMotion) return 1f
    val transition = rememberInfiniteTransition(label = "caret")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "caretAlpha",
    )
    return alpha
}

@Composable
private fun Caret(ink: Color) {
    val alpha = caretAlpha()
    Text("▍", style = EssageTheme.typography.body, color = ink, modifier = Modifier.alpha(alpha))
}

/** Plain text of a reply, for previews, notifications and Copy. */
fun plainPreview(markdown: String): String = Markdown.plain(markdown)
