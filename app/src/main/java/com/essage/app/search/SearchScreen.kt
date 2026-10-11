package com.essage.app.search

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.conversation.ConversationEntries
import com.essage.app.essageApp
import com.essage.app.ui.SharedKeys
import com.essage.app.ui.SharedBounds
import com.essage.app.util.TimeFormat
import com.essage.core.designsystem.component.EmptyState
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.GroupMonogram
import com.essage.core.designsystem.component.HairlineRule
import com.essage.core.designsystem.component.ListRow
import com.essage.core.designsystem.component.LoadingBar
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.theme.EssageTheme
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
    onOpenConversation: (threadId: Long, title: String, focusKey: String?, query: String?) -> Unit,
) {
    val app = LocalContext.current.essageApp
    val viewModel: SearchViewModel = viewModel { SearchViewModel(app.telephony.repository) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    SearchContent(
        state = state,
        onBack = onBack,
        onQueryChange = viewModel::setQuery,
        onOpenConversation = onOpenConversation,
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
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background)
            .imePadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = spacing.l, vertical = spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            GlyphButton(type = GlyphType.Back, label = "Back", onClick = onBack)
            Box(Modifier.weight(1f)) {
                SharedBounds(SharedKeys.SEARCH) { shared ->
                    SearchField(
                        value = state.query,
                        onValueChange = onQueryChange,
                        placeholder = "Messages, names, numbers",
                        modifier = shared.focusRequester(focus),
                    )
                }
            }
        }
        if (state.searching) LoadingBar() else Rule(thickness = EssageTheme.stroke.heavy)

        val query = state.query.trim()
        val navBars = WindowInsets.navigationBars.asPaddingValues()
        when {
            query.isEmpty() -> EmptyState(
                title = "Find anything.",
                eyebrow = "Search",
                detail = "Words in any message, contact names, phone numbers",
            )
            state.people.isEmpty() && state.groups.isEmpty() && !state.searching &&
                (query.length < SearchViewModel.MIN_BODY_QUERY || state.resultsFor == query) -> EmptyState(
                title = "No matches.",
                detail = "Nothing contains “$query”",
            )
            else -> Results(
                state = state,
                onOpenConversation = onOpenConversation,
                contentPadding = PaddingValues(
                    start = spacing.l,
                    end = spacing.l,
                    top = spacing.m,
                    bottom = spacing.xxxl + navBars.calculateBottomPadding(),
                ),
            )
        }
    }
}

@Composable
private fun Results(
    state: SearchUiState,
    onOpenConversation: (threadId: Long, title: String, focusKey: String?, query: String?) -> Unit,
    contentPadding: PaddingValues,
) {
    val now = remember(state.groups) { System.currentTimeMillis() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        if (state.people.isNotEmpty()) {
            item(key = "people", contentType = "header") {
                SectionHeader(index = 1, title = "People", trailing = state.people.size.toString())
            }
            items(state.people, key = { "person-${it.threadId}" }, contentType = { "person" }) { conversation ->
                ListRow(
                    title = conversation.title,
                    subtitle = conversation.recipients.joinToString(", ") { it.address },
                    leading = { ThreadMonogram(conversation) },
                    onClick = { onOpenConversation(conversation.threadId, conversation.title, null, null) },
                )
            }
        }
        if (state.groups.isNotEmpty()) {
            item(key = "messages", contentType = "header") {
                SectionHeader(
                    index = if (state.people.isEmpty()) 1 else 2,
                    title = "Messages",
                    trailing = "${state.hitCount} hits",
                    modifier = Modifier.padding(top = if (state.people.isEmpty()) 0.dp else EssageTheme.spacing.xl),
                )
            }
            state.groups.forEach { group ->
                item(key = "group-${group.threadId}", contentType = "group") {
                    GroupHeader(group)
                }
                items(group.hits, key = { "hit-" + ConversationEntries.keyOf(it.message) }, contentType = { "hit" }) { hit ->
                    HitRow(
                        hit = hit,
                        query = state.resultsFor,
                        now = now,
                        onClick = {
                            onOpenConversation(hit.threadId, group.title, ConversationEntries.keyOf(hit.message), state.resultsFor)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ThreadMonogram(conversation: Conversation) {
    if (conversation.isGroup) {
        GroupMonogram(count = conversation.recipients.size, size = 36.dp)
    } else {
        Monogram(name = conversation.title, size = 36.dp)
    }
}

@Composable
private fun GroupHeader(group: SearchGroup) {
    val spacing = EssageTheme.spacing
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = spacing.l, bottom = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.s),
    ) {
        Text(
            text = group.title,
            style = EssageTheme.typography.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = group.hits.size.toString().padStart(2, '0'),
            style = EssageTheme.typography.label,
            color = EssageTheme.colors.accentText,
        )
    }
    Rule(thickness = EssageTheme.stroke.regular)
}

@Composable
private fun HitRow(hit: SearchHit, query: String, now: Long, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val highlight = SpanStyle(background = colors.accent, color = colors.onAccent, fontWeight = FontWeight.Bold)
    val text = remember(hit.message.body, query, highlight) {
        highlighted(SearchText.excerpt(hit.message.body, query), highlight)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            Modifier.padding(vertical = spacing.m),
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            // A fixed minimum width keeps every hit's text on the same left edge ("12:07" vs "Sat").
            Column(
                Modifier
                    .widthIn(min = 44.dp)
                    .padding(top = spacing.xxs),
            ) {
                Text(
                    text = TimeFormat.conversationTime(hit.message.dateMillis, now),
                    style = type.caption,
                    color = colors.contentMuted,
                )
                Text(
                    text = if (hit.message.direction == Direction.Outgoing) "YOU" else "THEM",
                    style = type.label,
                    color = colors.contentMuted,
                )
            }
            Text(
                text = text,
                style = type.body,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        HairlineRule()
    }
}

private fun highlighted(excerpt: Excerpt, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    append(excerpt.text)
    excerpt.matches.forEach { addStyle(style, it.first, it.last + 1) }
}
