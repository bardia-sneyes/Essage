package com.essage.app.compose

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.essage.app.R
import com.essage.app.brands.SenderAvatar
import com.essage.app.essageApp
import com.essage.app.ui.CardLabel
import com.essage.app.ui.CardRow
import com.essage.app.ui.GroupCard
import com.essage.app.ui.LargeTitleScaffold
import com.essage.app.ui.NoticeCard
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.component.essageItem
import com.essage.core.designsystem.component.glass
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.localDigits
import com.essage.core.telephony.Brand
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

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
        NewMessageViewModel(
            repository = app.telephony.repository,
            contactSearch = ContactSearch(app),
            // The inbox the app already holds (its saved copy first), not a read of every conversation.
            recents = { NewMessageViewModel.recentsOf(app.inbox.lists.filterNotNull().first()) },
            saved = createSavedStateHandle(),
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    // After a refusal that the system will not ask about again, the button opens the app's settings instead.
    var needsSettings by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        needsSettings = !granted && activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.READ_CONTACTS)
        viewModel.refreshContactsAccess()
    }
    // Back from the app's settings there is no result: look again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshContactsAccess() }
    NewMessageContent(
        state = state,
        contactsNeedSettings = needsSettings,
        onRequestContacts = {
            if (needsSettings) {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                    )
                } catch (e: ActivityNotFoundException) {
                    Log.w("NewMessage", "No settings screen", e)
                }
            } else {
                permission.launch(Manifest.permission.READ_CONTACTS)
            }
        },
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
    /** The contacts notice's button: ask for the permission (or open settings, see [contactsNeedSettings]). */
    onRequestContacts: () -> Unit = {},
    contactsNeedSettings: Boolean = false,
) {
    val spacing = EssageTheme.spacing
    val colors = EssageTheme.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val gutter = Modifier.padding(horizontal = EssageTheme.spacing.gutter)

    LargeTitleScaffold(title = stringResource(R.string.media_new_message), onBack = onBack, imeAware = true) { stagger ->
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
                    stringResource(R.string.media_new_to),
                    style = EssageTheme.typography.label.copy(
                        fontFamily = EssageTheme.typography.fonts.semiBold,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.contentMuted,
                )
                EssageTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    placeholder = stringResource(if (state.picked.isEmpty()) R.string.media_new_name_or_number else R.string.media_new_add_someone),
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
                        .essageItem(this, EssageTheme.reducedMotion)
                        .padding(top = spacing.m),
                    verticalArrangement = Arrangement.spacedBy(spacing.m),
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
                        verticalArrangement = Arrangement.spacedBy(spacing.chipGap),
                    ) {
                        state.picked.forEach { recipient ->
                            val removeLabel = stringResource(R.string.media_new_remove, recipient.label)
                            Tag(
                                text = recipient.label,
                                selected = true,
                                glyph = GlyphType.Close,
                                onClick = { onRemove(recipient.address) },
                                // Looks chosen, but a tap removes it: a button, not a tab.
                                selectable = false,
                                modifier = Modifier.semantics { contentDescription = removeLabel },
                            )
                        }
                    }
                    EssageButton(
                        text = if (state.picked.size > 1) stringResource(R.string.media_new_start_group, state.picked.size) else stringResource(R.string.media_new_open_thread),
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
                GroupCard(gutter.padding(top = spacing.l).essageItem(this, EssageTheme.reducedMotion)) {
                    PickRow(
                        title = stringResource(R.string.media_new_text_number, number),
                        subtitle = stringResource(R.string.media_new_number),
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
                    CardLabel(stringResource(R.string.media_new_recent), glyph = GlyphType.Clock, trailing = localDigits(state.recents.size))
                    GroupCard {
                        state.recents.forEachIndexed { index, recipient ->
                            PickRow(
                                title = recipient.label,
                                subtitle = recipient.address,
                                brand = recipient.brand,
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
                    CardLabel(stringResource(R.string.media_new_contacts), trailing = localDigits(state.contacts.size))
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
                    text = stringResource(R.string.media_new_contacts_off),
                    glyph = GlyphType.Search,
                    modifier = gutter.padding(top = spacing.l),
                    action = {
                        EssageButton(
                            text = stringResource(if (contactsNeedSettings) R.string.media_new_contacts_open_settings else R.string.media_new_contacts_allow),
                            onClick = onRequestContacts,
                            style = EssageButtonStyle.Outline,
                        )
                    },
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
    brand: Brand? = null,
) {
    CardRow(
        title = title,
        subtitle = subtitle,
        onClick = onClick,
        divider = divider,
        dividerInset = 72.dp,
        subtitleMaxLines = 1,
        leading = { SenderAvatar(name = if (accent) "#" else title, brand = brand, accent = accent, size = 44.dp) },
        trailing = { GlyphButton(type = GlyphType.Plus, label = stringResource(R.string.media_new_add_to_group, title), onClick = onAdd, size = 40.dp) },
    )
}
