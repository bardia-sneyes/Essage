package com.essage.app.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.ListRow
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme

/**
 * Pick a contact or a recent sender, or type any number, then jump into its thread.
 * The + on a row gathers several people instead, for a group conversation.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewMessageScreen(
    onBack: () -> Unit,
    onOpenConversation: (threadId: Long, addresses: List<String>) -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val viewModel: NewMessageViewModel = viewModel {
        NewMessageViewModel(app.telephony.repository, ContactSearch(app))
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    NewMessageContent(
        state = state,
        onBack = onBack,
        onQueryChange = viewModel::setQuery,
        onChoose = { address, label -> viewModel.choose(address, label, onOpenConversation) },
        onAdd = viewModel::add,
        onRemove = viewModel::remove,
        onOpenPicked = { viewModel.openPicked(onOpenConversation) },
    )
}

/** The To line, picked recipients and the recent / contact lists, drawn from [state]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewMessageContent(
    state: NewMessageState,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onChoose: (address: String, label: String) -> Unit,
    onAdd: (address: String, label: String) -> Unit,
    onRemove: (address: String) -> Unit,
    onOpenPicked: () -> Unit,
) {
    val spacing = EssageTheme.spacing
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val choose: (String, String) -> Unit = onChoose

    Column(
        Modifier
            .fillMaxSize()
            .background(EssageTheme.colors.background)
            .imePadding(),
    ) {
        BackTopBar(title = "New message", onBack = onBack)
        Row(
            Modifier.padding(horizontal = spacing.l, vertical = spacing.s),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            Text("TO", style = EssageTheme.typography.label, color = EssageTheme.colors.accentText)
            EssageTextField(
                value = state.query,
                onValueChange = onQueryChange,
                placeholder = if (state.picked.isEmpty()) "Name or number" else "Add someone",
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus),
            )
        }
        if (state.picked.isNotEmpty()) {
            FlowRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = spacing.l, vertical = spacing.xs),
                horizontalArrangement = Arrangement.spacedBy(spacing.s),
                verticalArrangement = Arrangement.spacedBy(spacing.s),
            ) {
                state.picked.forEach { recipient ->
                    Tag(
                        text = recipient.label + " ×",
                        selected = true,
                        onClick = { onRemove(recipient.address) },
                        modifier = Modifier.semantics { contentDescription = "Remove ${recipient.label}" },
                    )
                }
            }
            EssageButton(
                text = if (state.picked.size > 1) "Start group · ${state.picked.size}" else "Open thread",
                onClick = onOpenPicked,
                style = EssageButtonStyle.Accent,
                enabled = !state.opening,
                modifier = Modifier.padding(horizontal = spacing.l, vertical = spacing.s),
            )
        }

        val navBars = WindowInsets.navigationBars.asPaddingValues()
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = spacing.l,
                end = spacing.l,
                top = spacing.m,
                bottom = spacing.xxxl + navBars.calculateBottomPadding(),
            ),
        ) {
            state.direct?.let { number ->
                item(key = "direct") {
                    PickRow(
                        title = "Text $number",
                        subtitle = "NEW NUMBER",
                        accent = true,
                        onClick = { choose(number, number) },
                        onAdd = { onAdd(number, number) },
                    )
                }
            }
            if (state.recents.isNotEmpty()) {
                item(key = "recents-header", contentType = "header") {
                    SectionHeader(index = 1, title = "Recent", trailing = state.recents.size.toString())
                }
                items(state.recents, key = { "recent-" + it.address }, contentType = { "pick" }) { recipient ->
                    PickRow(
                        title = recipient.label,
                        subtitle = recipient.address,
                        onClick = { choose(recipient.address, recipient.label) },
                        onAdd = { onAdd(recipient.address, recipient.label) },
                    )
                }
            }
            if (state.contacts.isNotEmpty()) {
                item(key = "contacts-header", contentType = "header") {
                    SectionHeader(
                        index = 2,
                        title = "Contacts",
                        trailing = state.contacts.size.toString(),
                        modifier = Modifier.padding(top = spacing.l),
                    )
                }
                items(state.contacts, key = { "contact-" + it.number + it.name }, contentType = { "pick" }) { contact ->
                    PickRow(
                        title = contact.name,
                        subtitle = listOfNotNull(contact.kind?.uppercase(), contact.number).joinToString(" · "),
                        onClick = { choose(contact.number, contact.name) },
                        onAdd = { onAdd(contact.number, contact.name) },
                    )
                }
            } else if (!state.contactsAllowed) {
                item(key = "contacts-off") {
                    Text(
                        text = "ALLOW CONTACTS IN SETTINGS TO SEARCH BY NAME",
                        style = EssageTheme.typography.label,
                        color = EssageTheme.colors.contentMuted,
                        modifier = Modifier.padding(vertical = spacing.l),
                    )
                }
            }
        }
    }
}

@Composable
private fun PickRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onAdd: () -> Unit,
    accent: Boolean = false,
) {
    ListRow(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        leading = { Monogram(name = if (accent) "#" else title, accent = accent) },
        trailing = { GlyphButton(type = GlyphType.Plus, label = "Add $title to the group", onClick = onAdd) },
    )
}
