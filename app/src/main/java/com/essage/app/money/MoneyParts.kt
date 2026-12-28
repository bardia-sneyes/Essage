package com.essage.app.money

import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.BankIcon
import com.essage.app.bank.MoneyText
import com.essage.app.essageApp
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.EssageSheetDialog
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.ShortMoney
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * The money book while a screen shows it; null until it is first read. [fresh] doesn't start from the
 * last one read, which may lack the texts that just came.
 */
@Composable
internal fun rememberMoneyState(fresh: Boolean = false): MoneyState? {
    val money = LocalContext.current.essageApp.money
    val flow = remember(money) {
        money.state.catch { e ->
            Log.w("Money", "Could not read the bank texts", e)
            emit(money.latest ?: MoneyState.EMPTY)
        }
    }
    return flow.collectAsStateWithLifecycle(initialValue = money.latest.takeUnless { fresh }).value
}

/** What the Money screens do with a movement. */
internal class MoneyActions(
    /** Null takes the label away. */
    val onLabel: (MoneyEntry, category: String?) -> Unit = { _, _ -> },
    val onNote: (MoneyEntry, String) -> Unit = { _, _ -> },
    /** Adds the user's own category and gives it to the movement. */
    val onNewCategory: (MoneyEntry, name: String) -> Unit = { _, _ -> },
    val onOpenText: (MoneyEntry) -> Unit = {},
)

@Composable
internal fun rememberMoneyActions(onOpenText: (MoneyEntry) -> Unit): MoneyActions {
    val app = LocalContext.current.essageApp
    return remember(app, onOpenText) {
        // The app's scope: leaving the screen must not lose a label.
        MoneyActions(
            onLabel = { entry, category -> app.appScope.launch { app.money.store.label(listOf(entry.key), category) } },
            onNote = { entry, note -> app.appScope.launch { app.money.store.note(entry.key, note) } },
            onNewCategory = { entry, name ->
                app.appScope.launch {
                    app.money.store.addCategory(name, entry.incoming)?.let { app.money.store.label(listOf(entry.key), it.id) }
                }
            },
            onOpenText = onOpenText,
        )
    }
}

/** An amount in a list: short on screen, in full for a screen reader. */
@Composable
internal fun Amount(rials: Long, modifier: Modifier = Modifier, incoming: Boolean? = null, style: TextStyle = EssageTheme.typography.body) {
    val context = LocalContext.current
    val whole = MoneyText.exactTomans(context, rials)
    val spoken = when (incoming) {
        null -> whole
        true -> stringResource(R.string.bank_deposited_spoken, whole)
        false -> stringResource(R.string.bank_withdrawn_spoken, whole)
    }
    val type = EssageTheme.typography
    Text(
        if (incoming == null) MoneyText.short(context, ShortMoney.amount(rials)) else MoneyNames.signed(context, incoming, rials),
        style = style.copy(fontFamily = type.fonts.medium, fontWeight = FontWeight.Medium, fontFeatureSettings = type.detail.fontFeatureSettings),
        maxLines = 1,
        modifier = modifier.semantics { contentDescription = spoken },
    )
}

/** Every category that fits, as chips; [onNew] adds one of the user's own at the end. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryChips(
    categories: List<MoneyCategory>,
    selected: String?,
    onPick: (MoneyCategory) -> Unit,
    modifier: Modifier = Modifier,
    onNew: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val gap = EssageTheme.spacing.chipGap
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(gap)) {
        categories.forEach { category ->
            key(category.id) {
                Tag(MoneyNames.category(context, category), selected = category.id == selected, onClick = { onPick(category) })
            }
        }
        if (onNew != null) Tag(stringResource(R.string.money_category_new), glyph = GlyphType.Plus, onClick = onNew)
    }
}

/** "More", as dots: beside three suggestions the word would take a line of its own. */
@Composable
internal fun MoreTag(onClick: () -> Unit) {
    val label = stringResource(R.string.money_more)
    Tag("•••", onClick = onClick, modifier = Modifier.semantics { contentDescription = label })
}

/** Asks for the name of the user's own category, and with [incoming] null whether it is for money in or out. */
@Composable
internal fun AddCategoryDialog(incoming: Boolean?, onAdd: (name: String, incoming: Boolean) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var side by rememberSaveable { mutableStateOf(incoming ?: false) }
    fun add() {
        if (name.isNotBlank()) onAdd(name.trim(), side)
    }
    EssageDialog(
        title = stringResource(R.string.money_category_add),
        onDismiss = onDismiss,
        content = {
            EssageTextField(
                value = name,
                onValueChange = { name = it.take(MAX_NAME) },
                placeholder = stringResource(R.string.money_category_name),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (incoming == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(EssageTheme.spacing.chipGap)) {
                    Tag(stringResource(R.string.money_side_out), selected = !side, onClick = { side = false })
                    Tag(stringResource(R.string.money_side_in), selected = side, onClick = { side = true })
                }
            }
        },
    ) {
        EssageButton(text = stringResource(R.string.inbox_cancel), onClick = onDismiss, style = EssageButtonStyle.Outline)
        EssageButton(text = stringResource(R.string.money_add), onClick = ::add, enabled = name.isNotBlank())
    }
}

/** One movement in full, over the screen: what it was for, a note, and the bank's text behind it. */
@Composable
internal fun MovementSheet(entry: MoneyEntry?, state: MoneyState, now: Long, actions: MoneyActions, onDismiss: () -> Unit) {
    // What it last showed, while it slides away.
    var shown by remember { mutableStateOf(entry) }
    if (entry != null) shown = entry
    var note by remember(shown?.key) { mutableStateOf(shown?.note.orEmpty()) }
    fun close() {
        shown?.let { if (note.trim() != it.note.orEmpty()) actions.onNote(it, note) }
        onDismiss()
    }
    EssageSheetDialog(visible = entry != null, onDismiss = ::close) {
        shown?.let { one ->
            MovementDetail(
                one,
                state,
                now,
                note = note,
                onNote = { note = it },
                actions = actions,
                onOpenText = {
                    close()
                    actions.onOpenText(one)
                },
            )
        }
    }
}

@Composable
internal fun MovementDetail(
    entry: MoneyEntry,
    state: MoneyState,
    now: Long,
    note: String,
    onNote: (String) -> Unit,
    actions: MoneyActions,
    onOpenText: () -> Unit,
) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val face = state.face(entry) ?: BankFace(stringResource(MoneyText.name(entry.movement.bank)))
    var adding by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(top = spacing.l), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            BankIcon(face)
            Column(Modifier.weight(1f)) {
                Text(MoneyNames.title(context, entry), style = type.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(MoneyNames.whenAndWhere(context, entry, face, now), style = type.detail, color = EssageTheme.colors.contentMuted)
            }
        }
        Text(
            MoneyNames.signed(context, entry.incoming, entry.rials, exact = true),
            style = type.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val why = when (entry.by) {
            MoneyEntry.By.Remembered -> R.string.money_by_remembered
            MoneyEntry.By.Text -> R.string.money_by_text
            else -> null
        }
        if (why != null) Text(stringResource(why), style = type.detail, color = EssageTheme.colors.contentMuted)
        CategoryChips(
            MoneyBooks.offered(entry.incoming, state.data),
            selected = entry.category?.id,
            // Tapping the user's own choice again takes it back.
            onPick = { actions.onLabel(entry, it.id.takeUnless { id -> entry.by == MoneyEntry.By.User && id == entry.category?.id }) },
            onNew = { adding = true },
        )
        EssageTextField(
            value = note,
            onValueChange = { onNote(it.take(MAX_NOTE)) },
            placeholder = stringResource(R.string.money_note),
            singleLine = false,
            modifier = Modifier.fillMaxWidth(),
        )
        EssageButton(text = stringResource(R.string.money_open_text), onClick = onOpenText, style = EssageButtonStyle.Outline)
    }
    if (adding) {
        AddCategoryDialog(
            incoming = entry.incoming,
            onAdd = { name, _ ->
                actions.onNewCategory(entry, name)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
}

private const val MAX_NAME = 30
private const val MAX_NOTE = 200
