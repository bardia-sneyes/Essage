package com.essage.app.money

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.BankIcon
import com.essage.app.bank.MoneyText
import com.essage.app.settings.SettingsSearch
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.GroupCard
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyRule
import com.essage.core.intelligence.ShortMoney
import kotlinx.coroutines.launch

/** The label editor over the screen, for the movement [key]; null slides it away. */
@Composable
internal fun MoneyEditorSheet(key: String?, state: MoneyState?, now: Long, actions: MoneyActions, onDismiss: () -> Unit) {
    val entry = remember(key, state) { state?.book?.entries?.firstOrNull { it.key == key } }
    // What it last showed, while it slides away.
    var shown by remember { mutableStateOf(entry) }
    if (entry != null) shown = entry
    EssageSheetDialog(visible = entry != null, onDismiss = onDismiss) {
        val one = shown ?: return@EssageSheetDialog
        val from = state ?: return@EssageSheetDialog
        key(one.key) { MoneyEditor(one, from, now, actions, onDismiss) }
    }
}

/**
 * Everything the user can say about one movement: what it was for (found by name, made on the spot,
 * or split over several), who it went to, a note, and whose money it was. Kept with Save.
 *
 * A rule for a shop or person isn't set here but in its conversation's settings.
 */
@Composable
internal fun MoneyEditor(entry: MoneyEntry, state: MoneyState, now: Long, actions: MoneyActions, onDismiss: () -> Unit, start: MoneyEdit? = null) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val muted = EssageTheme.colors.contentMuted
    val scope = rememberCoroutineScope()
    val face = state.face(entry) ?: BankFace(stringResource(MoneyText.name(entry.movement.bank)))
    val before = remember { MoneyEdit.of(entry, state.data) }
    var edit by remember { mutableStateOf(start ?: before) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    if (linking) {
        ContactPicker(
            state.contacts,
            onBack = { linking = false },
            onPick = {
                edit = edit.copy(contact = it.key, name = it.title)
                linking = false
            },
        )
        return
    }
    val offered = remember(state, entry) {
        val all = MoneyBooks.offered(entry.incoming, state.data)
        // Its own label stays in sight after its category was hidden.
        all + (entry.shares.mapNotNull { it.category } - all.toSet()).distinct()
    }
    // Under the sheet's handle, above its button: the rest scrolls.
    Column(Modifier.sheetHeight().padding(top = spacing.m), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            BankIcon(face)
            Column(Modifier.weight(1f)) {
                Text(
                    MoneyNames.kind(context, entry) + " · " + MoneyNames.whenAndWhere(context, entry, face, now),
                    style = type.detail,
                    color = muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(MoneyNames.signed(context, entry.incoming, entry.rials, exact = true), style = type.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            GlyphButton(GlyphType.Close, label = stringResource(R.string.inbox_cancel), onClick = onDismiss, bordered = false)
        }
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(spacing.m),
        ) {
            why(entry)?.let { Text(stringResource(it), style = type.detail, color = muted) }
            CategoryPicker(
                offered,
                chosen = if (edit.splits) edit.split.mapTo(HashSet()) { it.category } else setOfNotNull(edit.category),
                onPick = { edit = edit.picked(it.id, mayClear = entry.by == MoneyEntry.By.User || it.id != entry.category?.id) },
                onNew = { name ->
                    scope.launch { actions.onNewCategory(name, entry.incoming)?.let { if (it.id != edit.category) edit = edit.picked(it.id, mayClear = false) } }
                },
            )
            GroupCard {
                if (edit.splits) {
                    SplitRows(edit, entry, state.data.categories, onEdit = { edit = it })
                } else {
                    CardRow(
                        title = stringResource(R.string.money_split),
                        subtitle = stringResource(R.string.money_split_detail),
                        leading = { MoneyTile(MoneyIcon.Split) },
                        onClick = { edit = edit.startSplit() },
                    )
                }
                WhoRow(edit, entry, state, onName = { naming = true }, onOpenContact = {
                    onDismiss()
                    actions.onOpenContact(it)
                })
                val business = edit.business ?: state.book.isBusiness(entry.copy(business = null))
                CardRow(
                    title = stringResource(if (business) R.string.money_business else R.string.money_personal),
                    subtitle = stringResource(if (edit.business == null) R.string.money_side_detail else R.string.money_side_changed),
                    leading = { MoneyTile(if (business) MoneyIcon.Work else MoneyIcon.Person) },
                    trailing = { MoneyGlyph(MoneyIcon.Swap, size = 18.dp, color = muted) },
                    onClick = {
                        val account = state.book.isBusiness(entry.copy(business = null))
                        edit = edit.copy(business = (!business).takeIf { it != account })
                    },
                    divider = true,
                )
                if (offersAlways(entry, state, edit)) {
                    CardRow(
                        title = stringResource(R.string.money_always_amount),
                        subtitle = stringResource(R.string.money_always_amount_detail, MoneyText.tomans(context, entry.rials)),
                        leading = { MoneyTile(MoneyIcon.Repeat) },
                        trailing = { EssageSwitch(checked = edit.always, onCheckedChange = { edit = edit.copy(always = it) }) },
                        checked = edit.always,
                        onCheckedChange = { edit = edit.copy(always = it) },
                        divider = true,
                    )
                }
                CardRow(
                    title = stringResource(R.string.money_open_text),
                    leading = { MoneyTile(MoneyIcon.Chat) },
                    trailing = { Chevron() },
                    onClick = {
                        onDismiss()
                        actions.onOpenText(entry)
                    },
                    divider = true,
                )
            }
            EssageTextField(
                value = edit.note,
                onValueChange = { edit = edit.copy(note = it.take(MAX_NOTE)) },
                placeholder = stringResource(R.string.money_note),
                singleLine = false,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        EssageButton(
            text = stringResource(R.string.money_save),
            enabled = edit.canSave(entry.rials),
            onClick = {
                actions.onSave(entry, before, edit)
                onDismiss()
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (naming) {
        val known = MoneyEdit.payeeKey(entry, state.data) != null
        NameDialog(
            title = stringResource(if (entry.incoming) R.string.money_who_from else R.string.money_who_to),
            message = if (known) stringResource(R.string.money_who_every) else null,
            placeholder = entry.payee ?: stringResource(R.string.money_who_name),
            initial = edit.name,
            save = stringResource(R.string.money_done),
            mayBeBlank = true,
            onSave = {
                edit = edit.copy(name = it, contact = edit.contact.takeIf { _ -> it.isNotEmpty() })
                naming = false
            },
            onDismiss = { naming = false },
        ) {
            if (known && state.contacts.isNotEmpty()) {
                TextAction(stringResource(R.string.money_link_contact), onClick = {
                    naming = false
                    linking = true
                })
            }
        }
    }
}

private fun why(entry: MoneyEntry): Int? = when (entry.by) {
    MoneyEntry.By.Remembered -> R.string.money_by_remembered
    MoneyEntry.By.Rule -> R.string.money_by_rule
    MoneyEntry.By.Text -> R.string.money_by_text
    else -> null
}

/**
 * A payment that names nobody can only be known again by its amount: offered once that amount has
 * moved before.
 */
private fun offersAlways(entry: MoneyEntry, state: MoneyState, edit: MoneyEdit): Boolean {
    if (edit.splits || edit.category == null) return false
    if (edit.always || state.data.rule(MoneyRule.Kind.Amount, MoneyEdit.amountKey(entry)) != null) return true
    return entry.payee == null && entry.card == null && MoneyBooks.timesBefore(entry, state.book) > 0
}

/** Who it went to. A known conversation's row leads to its settings, where its rule is. */
@Composable
private fun WhoRow(edit: MoneyEdit, entry: MoneyEntry, state: MoneyState, onName: () -> Unit, onOpenContact: (MoneyContact) -> Unit) {
    val context = LocalContext.current
    // Out of the split's way: naming is for the whole payment.
    val contact = state.contact(edit.contact)
    val banks = entry.payee ?: entry.card?.let { stringResource(R.string.bank_card_ending, MoneyText.card(context, it)) }
    val called = edit.name.ifBlank { null }
    CardRow(
        title = called ?: contact?.title ?: banks ?: stringResource(if (entry.incoming) R.string.money_who_from else R.string.money_who_to),
        subtitle = when {
            contact != null -> stringResource(R.string.money_who_settings)
            called != null && banks != null && called != banks -> banks
            banks != null -> stringResource(R.string.money_who_code)
            else -> stringResource(R.string.money_who_name)
        },
        leading = { MoneyTile(if (entry.payee != null) MoneyIcon.Shop else MoneyIcon.Person) },
        trailing = {
            if (contact != null) TextAction(stringResource(R.string.money_change), onClick = onName) else Chevron()
        },
        onClick = { if (contact != null) onOpenContact(contact) else onName() },
        divider = true,
    )
}

/** The shares of a split: the first gets the rest, the others are typed in. */
@Composable
private fun SplitRows(edit: MoneyEdit, entry: MoneyEntry, categories: List<MoneyCategory>, onEdit: (MoneyEdit) -> Unit) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val rest = edit.rest(entry.rials)
    CardRow(
        title = stringResource(R.string.money_split),
        subtitle = when {
            edit.split.size < 2 -> stringResource(R.string.money_split_pick)
            rest <= 0 -> stringResource(R.string.money_split_over)
            else -> null
        },
        subtitleColor = if (rest <= 0) EssageTheme.colors.danger else EssageTheme.colors.contentMuted,
        leading = { MoneyTile(MoneyIcon.Split) },
        trailing = { GlyphButton(GlyphType.Close, label = stringResource(R.string.money_split_undo), onClick = { onEdit(edit.endSplit()) }, bordered = false) },
    )
    edit.split.forEachIndexed { i, share ->
        val category = categories.firstOrNull { it.id == share.category } ?: return@forEachIndexed
        val name = MoneyNames.category(context, category)
        key(share.category) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = spacing.cardPadding, vertical = spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                MoneyGlyph(MoneyIcon.of(category), size = 20.dp)
                Text(name, style = type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (i == 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(MoneyText.tomans(context, rest.coerceAtLeast(0)), style = type.bodyStrong, maxLines = 1)
                        if (edit.split.size > 1) Text(stringResource(R.string.money_split_rest), style = type.caption, color = EssageTheme.colors.contentMuted)
                    }
                } else {
                    EssageTextField(
                        value = share.tomans,
                        onValueChange = { typed ->
                            val clean = TomansField.clean(typed)
                            onEdit(edit.copy(split = edit.split.map { if (it.category == share.category) it.copy(tomans = clean) else it }))
                        },
                        placeholder = stringResource(R.string.bank_unit),
                        visualTransformation = rememberTomansField(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(150.dp),
                    )
                }
            }
        }
    }
}

/** Whose shop or card it is, out of the user's one-to-one conversations. */
@Composable
internal fun ContactPicker(contacts: List<MoneyContact>, onBack: () -> Unit, onPick: (MoneyContact) -> Unit) {
    val spacing = EssageTheme.spacing
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(contacts, query) { if (query.isBlank()) contacts else contacts.filter { SettingsSearch.matches(query, it.title) } }
    Column(Modifier.imePadding().padding(top = spacing.m), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphButton(GlyphType.Back, label = stringResource(R.string.inbox_back), onClick = onBack, bordered = false)
            Text(stringResource(R.string.money_link_contact), style = EssageTheme.typography.title)
        }
        SearchField(query, { query = it })
        LazyColumn(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp)) {
            items(found, key = { it.key }) { CardRow(title = it.title, onClick = { onPick(it) }) }
        }
    }
}

/** One label for several movements at once: a tap files them all. */
@Composable
internal fun BulkEditor(entries: List<MoneyEntry>, state: MoneyState, onPick: (MoneyCategory) -> Unit, onNew: ((String) -> Unit)?) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    Column(Modifier.sheetHeight().padding(top = spacing.m), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Text(
            pluralStringResource(R.plurals.money_picked, entries.size, MoneyText.digits(context, entries.size.toString())) + " · " +
                MoneyText.short(context, ShortMoney.amount(entries.sumOf { it.rials })),
            style = EssageTheme.typography.title,
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            CategoryPicker(offeredFor(entries, state), chosen = emptySet(), onPick = onPick, onNew = onNew)
        }
    }
}

/** What fits every one of [entries]. */
internal fun offeredFor(entries: List<MoneyEntry>, state: MoneyState): List<MoneyCategory> =
    entries.map { it.incoming }.distinct().let { sides ->
        MoneyBooks.offered(sides.firstOrNull() ?: false, state.data).filter { category -> sides.all(category::fits) }
    }

/** Clear of the status bar and the keyboard, however long the sheet. */
@Composable
private fun Modifier.sheetHeight(): Modifier = imePadding().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.86f).dp)

private const val MAX_NOTE = 200
