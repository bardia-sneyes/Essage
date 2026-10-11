package com.essage.app.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.essageApp
import com.essage.app.ui.BackTopBar
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Monogram
import com.essage.core.designsystem.component.Rule
import com.essage.core.designsystem.component.SectionHeader
import com.essage.core.designsystem.theme.EssageTheme

/** Pick a contact or a recent sender, or type any number, then jump into its thread. */
@Composable
fun NewMessageScreen(
    onBack: () -> Unit,
    onOpenConversation: (threadId: Long, address: String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.essageApp
    val viewModel: NewMessageViewModel = viewModel {
        NewMessageViewModel(app.telephony.repository, ContactSearch(app))
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val spacing = EssageTheme.spacing
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val open: (String) -> Unit = { address -> viewModel.open(address, onOpenConversation) }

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
                onValueChange = viewModel::setQuery,
                placeholder = "Name or number",
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus),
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
                        onClick = { open(number) },
                    )
                }
            }
            if (state.recents.isNotEmpty()) {
                item(key = "recents-header") { SectionHeader(index = 1, title = "Recent") }
                items(state.recents, key = { "recent-" + it.address }) { recipient ->
                    PickRow(
                        title = recipient.label,
                        subtitle = recipient.address,
                        onClick = { open(recipient.address) },
                    )
                }
            }
            if (state.contacts.isNotEmpty()) {
                item(key = "contacts-header") { SectionHeader(index = 2, title = "Contacts") }
                items(state.contacts, key = { "contact-" + it.number + it.name }) { contact ->
                    PickRow(
                        title = contact.name,
                        subtitle = listOfNotNull(contact.kind?.uppercase(), contact.number).joinToString(" · "),
                        onClick = { open(contact.number) },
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
    accent: Boolean = false,
) {
    val spacing = EssageTheme.spacing
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            Monogram(name = if (accent) "#" else title, accent = accent)
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = EssageTheme.typography.bodyStrong,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = EssageTheme.typography.caption,
                    color = EssageTheme.colors.contentMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Glyph(GlyphType.Send, color = EssageTheme.colors.contentMuted)
        }
        Rule(thickness = EssageTheme.stroke.hairline, color = EssageTheme.colors.lineSubtle)
    }
}
