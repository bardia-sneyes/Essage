package com.essage.app.linkpreview

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.essage.app.R
import com.essage.app.settings.LinkPreviews as LinkPreviewsSetting
import com.essage.app.util.Links
import com.essage.core.designsystem.component.softShadow
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import kotlinx.coroutines.launch

/** The link cards of the screen; null draws none. */
val LocalLinkPreviews = staticCompositionLocalOf<LinkPreviews?> { null }

/** Where a tapped "tap to load" card is. */
private enum class TapState { Idle, Loading, Failed, NeedsWifi }

/**
 * The card under a message with a link: the page's picture, title, a line about it and the
 * site's real address (beside the name the page gives itself, so a made-up name is easy to spot).
 *
 * The page is asked by itself only for the user's own messages ([outgoing]) and for senders saved
 * in contacts ([address]); for anyone else a small "tap to load preview" card waits for a tap, and
 * a blocked sender gets none. Nothing shows until there is something to show; a card already seen
 * is there on the first frame. Unknown sender (no [address]): tap to load.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LinkCard(
    url: String,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    address: String? = null,
    outgoing: Boolean = false,
) {
    val previews = LocalLinkPreviews.current ?: return
    var loaded by remember(url) { mutableStateOf(previews.peek(url)) }
    val trust by produceState(if (outgoing) LinkTrust.Auto else null, address, outgoing) {
        value = previews.trust(address, outgoing)
    }
    LaunchedEffect(url, trust) {
        if (loaded != null) return@LaunchedEffect
        when (trust) {
            LinkTrust.Auto -> loaded = previews.load(url)
            // A card seen before costs nothing to show again.
            LinkTrust.Tap -> loaded = previews.cached(url)
            else -> Unit
        }
    }
    var tap by remember(url) { mutableStateOf(TapState.Idle) }
    val scope = rememberCoroutineScope()
    if (loaded == null && trust == LinkTrust.Tap && previews.mode() != LinkPreviewsSetting.Off) {
        TapCard(
            url = url,
            state = tap,
            onTap = {
                if (tap == TapState.Loading) return@TapCard
                if (!previews.enabled()) {
                    tap = TapState.NeedsWifi
                    return@TapCard
                }
                tap = TapState.Loading
                scope.launch {
                    loaded = previews.load(url, manual = true)
                    tap = if (loaded == null) TapState.Failed else TapState.Idle
                }
            },
            onLongClick = onLongClick,
            modifier = modifier,
        )
        return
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
                SiteLine(
                    siteName = preview.siteName,
                    host = remember(url) { LinkHost.display(url) ?: Links.host(url) },
                    modifier = Modifier.padding(top = spacing.xs),
                )
            }
        }
    }
}

/** The site's real address, with the name the page gives itself in front of it when that adds anything. */
@Composable
private fun SiteLine(siteName: String?, host: String, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val name = siteName?.takeIf { it.isNotBlank() && !sameSite(it, host) }
    if (name == null) {
        Text(
            text = host,
            style = type.caption.copy(textDirection = TextDirection.Ltr),
            color = colors.contentMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }
    // The name gives way to the address when the line is short: the address is the part to trust.
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = name,
            style = type.caption.copy(textDirection = TextDirection.Content),
            color = colors.contentMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            text = " · ",
            style = type.caption,
            color = colors.contentMuted,
            maxLines = 1,
        )
        Text(
            text = host,
            style = type.caption.copy(textDirection = TextDirection.Ltr, fontWeight = FontWeight.SemiBold),
            color = colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Whether the page's own name for itself is just its address ("example.com" for example.com). */
internal fun sameSite(siteName: String, host: String): Boolean =
    siteName.trim().lowercase().removePrefix("www.") == host.lowercase()

/** The small card of a link that waits for a tap: the real address, and what a tap does. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TapCard(
    url: String,
    state: TapState,
    onTap: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val spacing = EssageTheme.spacing
    val shape = RoundedCornerShape(18.dp)
    val host = remember(url) { LinkHost.display(url) ?: Links.host(url) }
    val label = stringResource(
        when (state) {
            TapState.Idle -> R.string.linkcard_tap_to_load
            TapState.Loading -> R.string.linkcard_loading
            TapState.Failed -> R.string.linkcard_failed
            TapState.NeedsWifi -> R.string.linkcard_needs_wifi
        },
    )
    Column(
        modifier
            .widthIn(max = 300.dp)
            .clip(shape)
            .background(colors.incoming, shape)
            .border(1.dp, colors.glassBorder, shape)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.linkcard_tap_to_load),
                onClick = onTap,
                onLongClick = onLongClick,
            )
            .padding(horizontal = spacing.m, vertical = spacing.s),
    ) {
        Text(
            text = label,
            style = type.label.copy(textDirection = TextDirection.Content),
            color = colors.content,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = host,
            style = type.caption.copy(textDirection = TextDirection.Ltr),
            color = colors.contentMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = spacing.xxs),
        )
    }
}
