package com.essage.app.money

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.essage.app.R
import com.essage.app.bank.MoneyText
import com.essage.app.essageApp
import com.essage.app.settings.SettingsSearch
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.IconTile
import com.essage.core.data.MoneyStore
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.SearchField
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.designsystem.theme.rememberEssageHaptics
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.ShortMoney
import kotlinx.coroutines.async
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

/** What the Financials screens do with movements. */
internal class MoneyActions(
    /** Null takes the label away. */
    val onLabel: (movements: Collection<String>, category: String?) -> Unit = { _, _ -> },
    val onSave: (MoneyEntry, before: MoneyEdit, after: MoneyEdit) -> Unit = { _, _, _ -> },
    /** Adds the user's own category, or finds the one with that name. */
    val onNewCategory: suspend (name: String, incoming: Boolean) -> MoneyCategory? = { _, _ -> null },
    val onOpenText: (MoneyEntry) -> Unit = {},
    /** The conversation settings of who a shop or card belongs to. */
    val onOpenContact: (MoneyContact) -> Unit = {},
)

@Composable
internal fun rememberMoneyActions(onOpenText: (MoneyEntry) -> Unit, onOpenContact: (MoneyContact) -> Unit): MoneyActions {
    val app = LocalContext.current.essageApp
    return remember(app, onOpenText, onOpenContact) {
        fun store(work: suspend (MoneyStore) -> Unit) {
            // The app's scope: leaving the screen must not lose a label.
            app.appScope.launch { work(app.money.store) }
        }
        MoneyActions(
            onLabel = { movements, category ->
                store {
                    app.money.keepPayees(movements)
                    it.label(movements, category)
                }
            },
            onSave = { entry, before, after ->
                store {
                    app.money.keepPayees(listOf(entry.key))
                    after.save(it, entry, before)
                }
            },
            onNewCategory = { name, incoming -> app.appScope.async { app.money.store.addCategory(name, incoming) }.await() },
            onOpenText = onOpenText,
            onOpenContact = onOpenContact,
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

/** The one number a card is about: "20.45M Tomans", the word and the unit smaller in Persian. */
@Composable
internal fun HeroAmount(rials: Long, spoken: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val type = EssageTheme.typography
    val money = ShortMoney.amount(rials)
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = spoken }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val number = type.code.copy(fontSize = 38.sp, lineHeight = 46.sp, letterSpacing = 0.sp, fontFeatureSettings = type.detail.fontFeatureSettings)
        Text(MoneyText.digits(context, money.number) + stringResource(MoneyText.suffix(money.unit)), style = number, maxLines = 1, modifier = Modifier.alignByBaseline())
        val scale = MoneyText.scale(context, money.unit)
        if (scale.isNotEmpty()) Text(scale, style = type.title.copy(fontSize = 25.sp), maxLines = 1, modifier = Modifier.alignByBaseline())
        Text(
            stringResource(R.string.bank_unit),
            style = if (MoneyText.isPersian(context)) type.caption else type.detail,
            color = EssageTheme.colors.contentMuted,
            maxLines = 1,
            modifier = Modifier.alignByBaseline(),
        )
    }
}

/** A row's picture, like the ones in Settings. */
@Composable
internal fun MoneyTile(icon: MoneyIcon, modifier: Modifier = Modifier, hue: Float = 0.3f, danger: Boolean = false) =
    IconTile(modifier = modifier, hue = hue, danger = danger) { size, tint -> MoneyGlyph(icon, size = size, color = tint) }

/** "More", as dots: beside three suggestions the word would take a line of its own. */
@Composable
internal fun MoreTag(onClick: () -> Unit) {
    val label = stringResource(R.string.money_more)
    Tag("•••", onClick = onClick, modifier = Modifier.semantics { contentDescription = label })
}

/**
 * Categories as big squares, four across, under a field that finds one by name, or makes one of
 * what was typed ([onNew]).
 */
@Composable
internal fun CategoryPicker(
    categories: List<MoneyCategory>,
    chosen: Set<String>,
    onPick: (MoneyCategory) -> Unit,
    onNew: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    var query by rememberSaveable { mutableStateOf("") }
    val typed = query.trim()
    val named = categories.map { it to MoneyNames.category(context, it) }
    val found = if (typed.isEmpty()) named else named.filter { (_, name) -> SettingsSearch.matches(typed, name) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        SearchField(query, { query = it.take(MAX_NAME) }, placeholder = stringResource(if (onNew != null) R.string.money_find_or_make else R.string.money_find_category))
        val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f) 3 else 4
        if (found.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                found.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (category, name) ->
                            key(category.id) {
                                CategorySquare(category, name, category.id in chosen, Modifier.weight(1f)) {
                                    onPick(category)
                                    query = ""
                                }
                            }
                        }
                        repeat(columns - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (onNew != null && typed.isNotEmpty() && named.none { (_, name) -> SettingsSearch.normalize(name) == SettingsSearch.normalize(typed) }) {
            EssageButton(
                text = stringResource(R.string.money_make_category, typed),
                style = EssageButtonStyle.Outline,
                onClick = {
                    onNew(typed)
                    query = ""
                },
            )
        }
    }
}

@Composable
private fun CategorySquare(category: MoneyCategory, name: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = EssageTheme.colors
    val haptics = rememberEssageHaptics()
    val ink = if (chosen) colors.background else colors.content
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (chosen) colors.content else colors.content.copy(alpha = 0.05f))
            .selectable(chosen, role = Role.Checkbox) {
                haptics.tick()
                onClick()
            }
            .heightIn(min = 68.dp)
            .padding(horizontal = 3.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        MoneyGlyph(MoneyIcon.of(category), size = 22.dp, color = ink)
        Text(
            name,
            style = EssageTheme.typography.caption.copy(fontSize = 11.5.sp, letterSpacing = 0.sp),
            color = ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Two or three choices in one pill, the chosen one filled. */
@Composable
internal fun <T> Segments(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val colors = EssageTheme.colors
    val type = EssageTheme.typography
    val haptics = rememberEssageHaptics()
    Row(modifier.fillMaxWidth().clip(EssageTheme.shapes.pill).background(colors.content.copy(alpha = 0.06f)).padding(3.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(EssageTheme.shapes.pill)
                    .background(if (on) colors.content else androidx.compose.ui.graphics.Color.Transparent)
                    .selectable(on, role = Role.Tab) {
                        haptics.tick()
                        onSelect(value)
                    }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = type.label.copy(fontFamily = type.fonts.semiBold), color = if (on) colors.background else colors.contentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Asks for one short text: a name. [content] goes under the field. */
@Composable
internal fun NameDialog(
    title: String,
    placeholder: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    message: String? = null,
    initial: String = "",
    save: String = stringResource(R.string.money_save),
    mayBeBlank: Boolean = false,
    number: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    fun done() {
        if (mayBeBlank || text.isNotBlank()) onSave(text.trim())
    }
    EssageDialog(
        title = title,
        message = message,
        onDismiss = onDismiss,
        content = {
            EssageTextField(
                value = text,
                onValueChange = { text = if (number) TomansField.clean(it) else it.take(MAX_NAME) },
                placeholder = placeholder,
                visualTransformation = if (number) rememberTomansField() else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Done,
                    keyboardType = if (number) androidx.compose.ui.text.input.KeyboardType.Number else androidx.compose.ui.text.input.KeyboardType.Text,
                ),
                keyboardActions = KeyboardActions(onDone = { done() }),
                modifier = Modifier.fillMaxWidth(),
            )
            content()
        },
    ) {
        EssageButton(text = stringResource(R.string.inbox_cancel), onClick = onDismiss, style = EssageButtonStyle.Outline)
        EssageButton(text = save, onClick = ::done, enabled = mayBeBlank || text.isNotBlank())
    }
}

/** Tappable words, for something small beside a row. */
@Composable
internal fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val type = EssageTheme.typography
    Box(
        modifier.clip(EssageTheme.shapes.pill).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = type.label.copy(fontFamily = type.fonts.semiBold), maxLines = 1) }
}

internal const val MAX_NAME = 30
