package com.essage.app.starred

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.util.Addresses
import com.essage.app.essageApp
import com.essage.app.ui.CardRadius
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.MessageGlyph
import com.essage.app.ui.MessageGlyphIcon
import com.essage.app.ui.UNDO_WINDOW_MILLIS
import com.essage.app.ui.cardFill
import com.essage.app.util.TimeFormat
import com.essage.core.data.StarredMessage
import com.essage.core.data.StarredMessages
import com.essage.core.telephony.Brand
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.EssageSnackbarHost
import com.essage.core.designsystem.component.EssageSnackbarHostState
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SkeletonRows
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.EssageTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every starred message, most recently starred first. A tap opens it in its conversation. */
@Composable
fun StarredScreen(
    onBack: () -> Unit,
    onOpenMessage: (message: StarredMessage, brand: Brand?) -> Unit,
) {
    val app = LocalContext.current.essageApp
    val store = app.data.starred
    val flow = remember(store) {
        store.changes().catch { e ->
            Log.w("Starred", "Could not read starred messages", e)
            emit(emptyList())
        }
    }
    val stored by flow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val snackbar = remember { EssageSnackbarHostState() }
    val res = LocalContext.current.resources
    // Unstarred and waiting on undo: out of the list at once, taken out of the store when the window ends.
    var pending by remember { mutableStateOf(emptySet<String>()) }
    val starred = remember(stored, pending) { stored?.filter { it.key !in pending } }
    // Looked up as they are shown: a business's name is never kept with the star.
    val brandsUi by app.brands.ui.collectAsStateWithLifecycle()
    val brands by produceState(emptyMap<String, Brand>(), starred, brandsUi.revision) {
        value = withContext(Dispatchers.IO) {
            starred.orEmpty().filter { it.isTitledByNumber }.mapNotNull { m -> app.brands.find(m.address)?.let { m.key to it } }.toMap()
        }
    }
    StarredContent(
        starred = starred,
        brands = brands,
        now = remember(starred) { System.currentTimeMillis() },
        snackbar = snackbar,
        onBack = onBack,
        onOpen = { message ->
            scope.launch {
                // Deleting a thread does not unstar its messages; they are gone with it.
                val gone = try {
                    app.telephony.repository.conversation(message.threadId) == null
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.w("Starred", "Could not check thread ${message.threadId}", e)
                    false
                }
                if (gone) {
                    unstar(store, message.key)
                } else {
                    onOpenMessage(message, brands[message.key])
                }
            }
        },
        onUnstar = { message ->
            pending = pending + message.key
            scope.launch {
                val undone = try {
                    snackbar.show(
                        message = res.getString(R.string.media_starred_snack_removed),
                        actionLabel = res.getString(R.string.inbox_undo),
                        durationMillis = UNDO_WINDOW_MILLIS,
                    )
                } catch (e: CancellationException) {
                    // The screen went away within the window: the star is still taken off.
                    app.appScope.launch { unstar(store, message.key) }
                    throw e
                }
                if (!undone) unstar(store, message.key)
                pending = pending - message.key
            }
        },
    )
}

private suspend fun unstar(store: StarredMessages, key: String) {
    try {
        store.unstar(listOf(key))
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.e("Starred", "Unstar failed", e)
    }
}

/** Starred in a conversation with one unsaved sender, so its title is just the address. */
private val StarredMessage.isTitledByNumber: Boolean get() = title.isEmpty() || title == address || Addresses.same(title, address)

/** The list as drawn from [starred] (null while loading). */
@Composable
internal fun StarredContent(
    starred: List<StarredMessage>?,
    now: Long,
    onBack: () -> Unit,
    onOpen: (StarredMessage) -> Unit,
    onUnstar: (StarredMessage) -> Unit,
    /** The listed businesses among [starred], by message key. */
    brands: Map<String, Brand> = emptyMap(),
    /** Where "Removed from starred, Undo" shows; null shows nothing. */
    snackbar: EssageSnackbarHostState? = null,
) {
    val spacing = EssageTheme.spacing
    val gutter = Modifier.padding(horizontal = EssageTheme.spacing.gutter)
    val reduced = EssageTheme.reducedMotion
    LargeTitleScaffold(
        title = stringResource(R.string.media_starred_title),
        subtitle = starred?.takeIf { it.isNotEmpty() }?.let { pluralStringResource(R.plurals.media_messages_count, it.size, it.size) },
        onBack = onBack,
        overlay = { if (snackbar != null) EssageSnackbarHost(state = snackbar) },
    ) { stagger ->
        when {
            starred == null -> item(key = "loading") { SkeletonRows() }
            starred.isEmpty() -> item(key = "empty") {
                EmptyState(
                    title = stringResource(R.string.media_starred_empty_title),
                    detail = stringResource(R.string.media_starred_empty_detail),
                    glyph = GlyphType.Sparkle,
                    modifier = with(stagger) { Modifier.enter("empty", 1) }.padding(top = spacing.xl),
                )
            }
            else -> {
                item(key = "gap", contentType = "gap") { Spacer(Modifier.height(spacing.s)) }
                // One lazy item per message (keyed), drawn as the rows of one card.
                itemsIndexed(
                    items = starred,
                    key = { _, message -> "star-${message.key}" },
                    contentType = { _, _ -> "starred" },
                ) { index, message ->
                    val shape = RoundedCornerShape(
                        topStart = if (index == 0) CardRadius else 0.dp,
                        topEnd = if (index == 0) CardRadius else 0.dp,
                        bottomStart = if (index == starred.lastIndex) CardRadius else 0.dp,
                        bottomEnd = if (index == starred.lastIndex) CardRadius else 0.dp,
                    )
                    Box(
                        with(stagger) { Modifier.enter("star-${message.key}", index.coerceAtMost(EssageMotion.STAGGER_LIMIT) + 1) }
                            .essageItem(this, reduced)
                            .then(gutter)
                            .clip(shape)
                            .background(cardFill()),
                    ) {
                        StarredRow(
                            message = message,
                            brand = brands[message.key],
                            now = now,
                            divider = index > 0,
                            onClick = { onOpen(message) },
                            onUnstar = { onUnstar(message) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StarredRow(
    message: StarredMessage,
    brand: Brand?,
    now: Long,
    divider: Boolean,
    onClick: () -> Unit,
    onUnstar: () -> Unit,
) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val spacing = EssageTheme.spacing
    val title = brand?.name ?: message.title
    com.essage.app.ui.CardRow(
        title = if (message.outgoing) stringResource(R.string.media_starred_you_to, title) else title.ifEmpty { message.address },
        subtitle = message.text.ifEmpty { stringResource(R.string.media_attachment) },
        subtitleMaxLines = 3,
        subtitleColor = colors.content.copy(alpha = 0.82f),
        divider = divider,
        dividerInset = 72.dp,
        onClick = onClick,
        leading = { SenderAvatar(name = title.ifEmpty { message.address }, brand = brand, size = 44.dp) },
        trailing = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    MessageGlyphIcon(MessageGlyph.StarFilled, size = 11.dp, color = colors.contentMuted)
                    Text(
                        text = TimeFormat.conversationTime(message.dateMillis, now),
                        style = type.caption.copy(textDirection = TextDirection.ContentOrLtr),
                        color = colors.contentMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                    )
                }
                GlyphButton(type = GlyphType.Close, label = stringResource(R.string.media_starred_unstar), onClick = onUnstar, size = 32.dp, bordered = false)
            }
        },
    )
}
