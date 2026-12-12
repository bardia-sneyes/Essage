package com.essage.app.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.conversation.ConversationEntries
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.GroupCard
import com.essage.app.ui.SharedBounds
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.Stagger
import com.essage.app.ui.rememberStagger
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.component.Counter
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.GlassSurface
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.component.backdropSource
import com.essage.core.designsystem.component.rememberBackdrop
import com.essage.core.designsystem.theme.EssageMotion
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.orSnap
import com.essage.core.designsystem.theme.rememberPersianText
import com.essage.core.designsystem.theme.withPersianFont
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.SearchHit

/**
 * Search across threads (names, numbers) and message text. Message hits are grouped by thread
 * with the match highlighted; a tap opens the thread scrolled to that message.
 */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenConversation: (threadId: Long, title: String, focusKey: String?, query: String?, brand: Brand?) -> Unit,
) {
    val app = LocalContext.current.essageApp
    val viewModel: SearchViewModel = viewModel { SearchViewModel(app.telephony.repository, app.data.conversations, app.data.spam) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    SearchContent(
        state = state,
        onBack = onBack,
        onQueryChange = viewModel::setQuery,
        onOpenConversation = { threadId, title, focusKey, query ->
            val brand = state.people.firstOrNull { it.threadId == threadId }?.brand ?: state.groups.firstOrNull { it.threadId == threadId }?.brand
            onOpenConversation(threadId, title, focusKey, query, brand)
        },
    )
}

/** Search field and results, drawn from [state]. */
@Composable
internal fun SearchContent(
    state: SearchUiState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onOpenConversation: (threadId: Long, title: String, focusKey: String?, query: String?) -> Unit,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // The field edits its own copy and tells the view model: a round trip through the state flow
    // per key could hand back an older text and drop what was typed meanwhile. Saved across rotation
    // and process death; a restored text is given to the (new) view model once.
    var text by rememberSaveable { mutableStateOf(state.query) }
    LaunchedEffect(Unit) { if (text != state.query) onQueryChange(text) }
    val backdrop = rememberBackdrop()
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0 } }
    var barHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val navBars = WindowInsets.navigationBars.asPaddingValues()
    val stagger = rememberStagger()

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .imePadding(),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .backdropSource(backdrop),
        ) {
            AuroraBackground(
                Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                intensity = 0.55f,
            )
            val query = state.query.trim()
            val top = with(density) { barHeight.toDp() }
            val showing = when {
                query.isEmpty() -> SearchShows.Prompt
                state.people.isEmpty() && state.groups.isEmpty() && !state.searching &&
                    (query.length < SearchViewModel.MIN_BODY_QUERY || state.resultsFor == query) -> SearchShows.NoMatches
                else -> SearchShows.Results
            }
            val reduced = EssageTheme.reducedMotion
            // The prompt, "no matches" and the results cross-fade instead of cutting on a keystroke.
            AnimatedContent(
                targetState = showing,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    fadeIn(EssageMotion.crossfade<Float>().orSnap(reduced)) togetherWith
                        fadeOut(EssageMotion.crossfade<Float>().orSnap(reduced))
                },
                label = "searchShows",
            ) { shows ->
                when (shows) {
                    SearchShows.Prompt -> EmptyState(
                        title = stringResource(R.string.media_search_empty_title),
                        detail = stringResource(R.string.media_search_empty_detail),
                        glyph = GlyphType.Search,
                        modifier = Modifier.padding(top = top + spacing.xl),
                    )
                    SearchShows.NoMatches -> EmptyState(
                        title = stringResource(R.string.media_search_no_matches),
                        detail = stringResource(R.string.media_search_no_matches_detail, query),
                        glyph = GlyphType.Search,
                        modifier = Modifier.padding(top = top + spacing.xl),
                    )
                    SearchShows.Results -> Results(
                        state = state,
                        listState = listState,
                        stagger = stagger,
                        onOpenConversation = onOpenConversation,
                        contentPadding = PaddingValues(
                            start = EssageTheme.spacing.gutter,
                            end = EssageTheme.spacing.gutter,
                            top = top + spacing.xs,
                            bottom = spacing.xxxl + navBars.calculateBottomPadding(),
                        ),
                    )
                }
            }
        }

        // The bar: transparent over the aurora, frosted once results scroll under it.
        val glass by animateFloatAsState(
            targetValue = if (scrolled) 1f else 0f,
            animationSpec = EssageMotion.standard<Float>().orSnap(EssageTheme.reducedMotion),
            label = "searchBarGlass",
        )
        val line = colors.lineSubtle
        Box(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { barHeight = it.height },
        ) {
            GlassSurface(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = glass }
                    .drawBehind { drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) },
                shape = RectangleShape,
                backdrop = backdrop,
                border = false,
            ) {}
            Column {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = spacing.gutter, end = spacing.gutter, top = spacing.s, bottom = spacing.m),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing.m - spacing.xxs),
                ) {
                    GlyphButton(type = GlyphType.Back, label = stringResource(R.string.media_back), onClick = onBack)
                    Box(Modifier.weight(1f)) {
                        SharedBounds(SharedKeys.SEARCH, remeasure = true) { shared ->
                            SearchField(
                                value = text,
                                onValueChange = {
                                    text = it
                                    onQueryChange(it)
                                },
                                placeholder = stringResource(R.string.media_search_placeholder),
                                modifier = shared.focusRequester(focus),
                            )
                        }
                    }
                }
            }
            // Over the bar's bottom edge, so searching doesn't push the results down by its height.
            if (state.searching) LoadingBar(Modifier.align(Alignment.BottomStart))
        }
    }
}

/** What the search screen shows under its bar. */
private enum class SearchShows { Prompt, NoMatches, Results }

@Composable
private fun Results(
    state: SearchUiState,
    listState: LazyListState,
    stagger: Stagger,
    onOpenConversation: (threadId: Long, title: String, focusKey: String?, query: String?) -> Unit,
    contentPadding: PaddingValues,
) {
    val now = remember(state.groups) { System.currentTimeMillis() }
    // Threads whose hits are all listed; the others show the newest few.
    var expanded by rememberSaveable { mutableStateOf(emptySet<Long>()) }
    var order = 0
    val reduced = EssageTheme.reducedMotion
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        if (state.people.isNotEmpty()) {
            val at = order++
            item(key = "people", contentType = "people") {
                Column(with(stagger) { Modifier.essageItem(this@item, reduced).enter("people", at) }) {
                    CardLabel(stringResource(R.string.media_people), trailing = localDigits(state.people.size))
                    GroupCard {
                        state.people.forEachIndexed { index, conversation ->
                            CardRow(
                                title = conversation.title,
                                subtitle = conversation.recipients.joinToString(", ") { it.address },
                                leading = { ThreadMonogram(conversation) },
                                trailing = { Chevron() },
                                divider = index > 0,
                                subtitleMaxLines = 1,
                                onClick = { onOpenConversation(conversation.threadId, conversation.title, null, null) },
                            )
                        }
                    }
                }
            }
        }
        if (state.groups.isNotEmpty()) {
            item(key = "messages", contentType = "label") {
                CardLabel(
                    stringResource(R.string.media_messages),
                    trailing = pluralStringResource(R.plurals.media_search_matches, state.hitCount, state.hitCount),
                    modifier = Modifier
                        .essageItem(this, reduced)
                        .padding(top = EssageTheme.spacing.s),
                )
            }
            state.groups.forEach { group ->
                val at = order++
                item(key = "group-${group.threadId}", contentType = "group") {
                    GroupCard(
                        with(stagger) { Modifier.essageItem(this@item, reduced).enter("group-${group.threadId}", at) }
                            .padding(bottom = EssageTheme.spacing.m),
                    ) {
                        GroupHeader(group)
                        val showAll = group.threadId in expanded
                        val shown = if (showAll) group.hits else group.hits.take(COLLAPSED_HITS)
                        shown.forEach { hit ->
                            val key = ConversationEntries.keyOf(hit.message)
                            HitRow(
                                hit = hit,
                                query = state.resultsFor,
                                now = now,
                                hidden = key in state.hiddenHits,
                                onClick = { onOpenConversation(hit.threadId, group.title, key, state.resultsFor) },
                            )
                        }
                        if (group.hits.size > COLLAPSED_HITS) {
                            ShowAllRow(
                                total = group.hits.size,
                                showingAll = showAll,
                                onClick = { expanded = if (showAll) expanded - group.threadId else expanded + group.threadId },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThreadMonogram(conversation: Conversation) {
    if (conversation.isGroup) {
        GroupMonogram(count = conversation.recipients.size, size = 40.dp)
    } else {
        SenderAvatar(name = conversation.title, brand = conversation.brand, size = 40.dp)
    }
}

@Composable
private fun GroupHeader(group: SearchGroup) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.cardPadding, bottom = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        SenderAvatar(name = group.title, brand = group.brand, size = 32.dp)
        Text(
            text = rememberPersianText(group.title),
            style = EssageTheme.typography.bodyStrong.copy(textDirection = TextDirection.ContentOrLtr),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Counter(group.hits.size, accent = false)
    }
}

@Composable
private fun HitRow(hit: SearchHit, query: String, now: Long, hidden: Boolean, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val highlight = SpanStyle(
        background = colors.accent.copy(alpha = if (colors.isDark) 0.32f else 0.16f),
        color = colors.content,
        fontWeight = FontWeight.SemiBold,
    )
    val persian = type.fonts.persian
    val hiddenNote = stringResource(R.string.inbox_hidden_snippet)
    val text = remember(hit.message.body, query, highlight, persian, hidden, hiddenNote) {
        // A hidden text shows the inbox's note instead, with nothing highlighted.
        if (hidden) {
            AnnotatedString(hiddenNote)
        } else {
            highlighted(SearchText.excerpt(hit.message.body, query), highlight).withPersianFont(persian)
        }
    }
    val outgoing = hit.message.direction == Direction.Outgoing
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = spacing.cardPadding, vertical = spacing.rowV),
        verticalArrangement = Arrangement.spacedBy(spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s)) {
            Text(
                text = stringResource(if (outgoing) R.string.media_search_you else R.string.media_search_them),
                style = type.caption.copy(fontFamily = type.fonts.semiBold, fontWeight = FontWeight.SemiBold),
                color = if (outgoing) colors.accentText else colors.contentMuted,
            )
            Text("·", style = type.caption, color = colors.contentMuted)
            Text(
                text = TimeFormat.conversationTime(hit.message.dateMillis, now),
                style = type.caption,
                color = colors.contentMuted,
            )
        }
        Text(
            text = text,
            style = type.bodySmall,
            color = if (hidden) colors.contentMuted else Color.Unspecified,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ShowAllRow(total: Int, showingAll: Boolean, onClick: () -> Unit) {
    val spacing = EssageTheme.spacing
    Text(
        text = stringResource(if (showingAll) R.string.media_search_show_fewer else R.string.media_search_show_all, total),
        style = EssageTheme.typography.label.copy(
            fontFamily = EssageTheme.typography.fonts.semiBold,
            fontWeight = FontWeight.SemiBold,
        ),
        color = EssageTheme.colors.accentText,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.cardPadding, vertical = spacing.m),
    )
}

/** Message hits listed under a thread before "Show all". */
private const val COLLAPSED_HITS = 3

private fun highlighted(excerpt: Excerpt, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(excerpt.text)
    excerpt.matches.forEach { addStyle(style, it.first, it.last + 1) }
}
