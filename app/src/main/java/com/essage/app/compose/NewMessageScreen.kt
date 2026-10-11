package com.essage.app.compose

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.NoticeCard
import com.essage.app.ui.ScreenGutter
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.glass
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
    val colors = EssageTheme.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val gutter = Modifier.padding(horizontal = ScreenGutter)

    LargeTitleScaffold(title = "New message", onBack = onBack, imeAware = true) { stagger ->
        item(key = "to", contentType = "to") {
            Row(
                with(stagger) { Modifier.enter("to", 1) }
                    .then(gutter)
                    .padding(top = spacing.s)
                    .fillMaxWidth()
                    .glass(EssageTheme.shapes.pill, colors)
                    .padding(start = spacing.l),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
            ) {
                Text(
                    "To",
                    style = EssageTheme.typography.label.copy(
                        fontFamily = EssageTheme.typography.fonts.semiBold,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.contentMuted,
                )
                EssageTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    placeholder = if (state.picked.isEmpty()) "Name or number" else "Add someone",
                    shape = EssageTheme.shapes.pill,
                    framed = false,
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(focus),
                )
            }
        }
        if (state.picked.isNotEmpty()) {
            item(key = "picked", contentType = "picked") {
                Column(
                    gutter
                        .animateItem()
                        .padding(top = spacing.m),
                    verticalArrangement = Arrangement.spacedBy(spacing.m),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.s),
                        verticalArrangement = Arrangement.spacedBy(spacing.s),
                    ) {
                        state.picked.forEach { recipient ->
                            Tag(
                                text = recipient.label,
                                selected = true,
                                glyph = GlyphType.Close,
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
                        leading = { Glyph(GlyphType.Compose, size = 20.dp) },
                    )
                }
            }
        }
        state.direct?.let { number ->
            item(key = "direct", contentType = "direct") {
                GroupCard(gutter.padding(top = spacing.l).animateItem()) {
                    PickRow(
                        title = "Text $number",
                        subtitle = "New number",
                        accent = true,
                        onClick = { onChoose(number, number) },
                        onAdd = { onAdd(number, number) },
                    )
                }
            }
        }
        if (state.recents.isNotEmpty()) {
            item(key = "recents", contentType = "list") {
                Column(with(stagger) { Modifier.enter("recents", 2) }.then(gutter)) {
                    CardLabel("Recent", glyph = GlyphType.Clock, trailing = state.recents.size.toString())
                    GroupCard {
                        state.recents.forEachIndexed { index, recipient ->
                            PickRow(
                                title = recipient.label,
                                subtitle = recipient.address,
                                divider = index > 0,
                                onClick = { onChoose(recipient.address, recipient.label) },
                                onAdd = { onAdd(recipient.address, recipient.label) },
                            )
                        }
                    }
                }
            }
        }
        if (state.contacts.isNotEmpty()) {
            item(key = "contacts", contentType = "list") {
                Column(with(stagger) { Modifier.enter("contacts", 3) }.then(gutter)) {
                    CardLabel("Contacts", trailing = state.contacts.size.toString())
                    GroupCard {
                        state.contacts.forEachIndexed { index, contact ->
                            PickRow(
                                title = contact.name,
                                subtitle = listOfNotNull(contact.kind, contact.number).joinToString(" · "),
                                divider = index > 0,
                                onClick = { onChoose(contact.number, contact.name) },
                                onAdd = { onAdd(contact.number, contact.name) },
                            )
                        }
                    }
                }
            }
        } else if (!state.contactsAllowed) {
            item(key = "contacts-off") {
                NoticeCard(
                    text = "Allow contacts in system settings to search by name.",
                    glyph = GlyphType.Search,
                    modifier = gutter.padding(top = spacing.l),
                )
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
    divider: Boolean = false,
) {
    CardRow(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        divider = divider,
        dividerInset = 72.dp,
        subtitleMaxLines = 1,
        leading = { Monogram(name = if (accent) "#" else title, accent = accent, size = 44.dp) },
        trailing = { GlyphButton(type = GlyphType.Plus, label = "Add $title to the group", onClick = onAdd, size = 40.dp) },
    )
}
