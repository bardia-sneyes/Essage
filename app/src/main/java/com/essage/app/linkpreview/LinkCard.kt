package com.essage.app.linkpreview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.essage.app.R
import com.essage.app.util.Links
import com.essage.core.designsystem.component.softShadow
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap

/** The link cards of the screen; null draws none. */
val LocalLinkPreviews = staticCompositionLocalOf<LinkPreviews?> { null }

/**
 * The card under a message with a link: the page's picture, title, a line about it and its
 * site. Nothing shows until there is something to show (no placeholder); a card already seen
 * is there on the first frame.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LinkCard(url: String, onLongClick: () -> Unit, modifier: Modifier = Modifier) {
    val previews = LocalLinkPreviews.current ?: return
    var loaded by remember(url) { mutableStateOf(previews.peek(url)) }
    LaunchedEffect(url) {
        if (loaded == null) loaded = previews.load(url)
    }
    val reduced = EssageTheme.reducedMotion
    // Already known: no entrance, so a thread opened again doesn't shuffle.
    val known = remember(url) { loaded != null }
    AnimatedVisibility(
        visible = loaded != null,
        enter = if (known) {
            fadeIn(EssageMotion.snappy<Float>().orSnap(true))
        } else {
            expandVertically(EssageMotion.standard<IntSize>().orSnap(reduced)) + fadeIn(EssageMotion.standard<Float>().orSnap(reduced))
        },
        modifier = modifier,
    ) {
        val card = loaded ?: return@AnimatedVisibility
        val colors = EssageTheme.colors
        val type = EssageTheme.typography
        val spacing = EssageTheme.spacing
        val shape = RoundedCornerShape(18.dp)
        val uri = LocalUriHandler.current
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .softShadow(shape, EssageTheme.elevation.low, colors.shadow, enabled = !colors.isDark)
                .clip(shape)
                .background(colors.incoming, shape)
                .border(1.dp, colors.glassBorder, shape)
                .combinedClickable(
                    onClickLabel = stringResource(R.string.set_open_link),
                    onClick = {
                        try {
                            uri.openUri(url)
                        } catch (e: IllegalArgumentException) {
                            // Nothing on the phone opens it.
                        }
                    },
                    onLongClick = onLongClick,
                ),
        ) {
            if (card.image != null) {
                AsyncImage(
                    model = card.image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.91f)
                        .background(colors.surfaceRaised),
                )
            }
            Column(Modifier.padding(horizontal = spacing.m, vertical = spacing.s + spacing.xxs)) {
                val preview = card.preview
                if (!preview.title.isNullOrBlank()) {
                    Text(
                        text = preview.title,
                        style = type.bodyStrong.copy(fontWeight = FontWeight.SemiBold, textDirection = TextDirection.Content),
                        color = colors.content,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!preview.description.isNullOrBlank()) {
                    Text(
                        text = preview.description,
                        style = type.label.copy(textDirection = TextDirection.Content),
                        color = colors.contentMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = spacing.xxs),
                    )
                }
                Text(
                    text = preview.siteName?.takeIf { it.isNotBlank() } ?: Links.host(url),
                    style = type.caption,
                    color = colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = spacing.xs),
                )
            }
        }
    }
}
