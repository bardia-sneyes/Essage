package com.essage.app.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.BankIcon
import com.essage.app.bank.MoneyText
import com.essage.app.essageApp
import com.essage.app.money.LimitMeter
import com.essage.app.money.MAX_NAME
import com.essage.app.money.MoneyGlyph
import com.essage.app.money.MoneyIcon
import com.essage.app.money.MoneyNames
import com.essage.app.money.MoneyState
import com.essage.app.money.MoneyTile
import com.essage.app.money.NameDialog
import com.essage.app.money.TomansField
import com.essage.app.money.rememberMoneyState
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.GroupCard
import com.essage.app.ui.IconTile
import com.essage.app.ui.LargeTitleScaffold
import com.essage.core.data.MoneyStore
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyRule
import kotlinx.coroutines.launch

/** What Settings > Financials opens. */
enum class MoneyPage(val route: String, val title: Int) {
    Categories("categories", R.string.set_money_categories),
    Rules("rules", R.string.set_money_rules),
    Limits("limits", R.string.set_money_limits),
    Banks("banks", R.string.set_money_banks),
}

@Composable
fun MoneySettingsScreen(page: MoneyPage, onBack: () -> Unit) {
    val app = LocalContext.current.essageApp
    MoneyPageContent(
        page,
        rememberMoneyState(),
        now = remember { System.currentTimeMillis() },
        // The app's scope: leaving the page must not lose a change.
        onStore = { work -> app.appScope.launch { work(app.money.store) } },
        onBack = onBack,
    )
}

@Composable
internal fun MoneyPageContent(page: MoneyPage, state: MoneyState?, now: Long, onStore: (suspend (MoneyStore) -> Unit) -> Unit = {}, onBack: () -> Unit = {}) {
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf<Boolean?>(null) }
    LargeTitleScaffold(title = stringResource(page.title), onBack = onBack) {
        if (state == null) return@LargeTitleScaffold
        when (page) {
            MoneyPage.Categories -> categories(state, onOpen = { category = it }, onAdd = { adding = it })
            MoneyPage.Rules -> rules(state, onStore)
            MoneyPage.Limits -> limits(state, now, onOpen = { category = it })
            MoneyPage.Banks -> banks(state)
        }
    }
    val found = state?.data?.categories?.firstOrNull { it.id == category }
    if (page == MoneyPage.Limits && found != null) {
        LimitDialog(found, onDismiss = { category = null }) { rials ->
            onStore { it.setLooks(listOf(state.data.look(found.id).copy(limitRials = rials))) }
            category = null
        }
    }
    if (page == MoneyPage.Categories && state != null) {
        var last by remember { mutableStateOf(found) }
        if (found != null) last = found
        EssageSheetDialog(visible = found != null, onDismiss = { category = null }) {
            last?.let { CategorySheet(it, state.data, onStore, onDone = { category = null }) }
        }
    }
    adding?.let { incoming ->
        NameDialog(
            title = stringResource(R.string.money_category_add),
            placeholder = stringResource(R.string.money_category_name),
            save = stringResource(R.string.money_add),
            onSave = { name ->
                onStore { it.addCategory(name, incoming) }
                adding = null
            },
            onDismiss = { adding = null },
        )
    }
}

internal fun MoneyData.look(id: String): MoneyLook = looks[id] ?: MoneyLook(id)

/** The places every category has once [id] is [by] places further among those of its side. */
internal fun MoneyData.moved(id: String, by: Int): List<MoneyLook> {
    val order = categories.toMutableList()
    val from = order.indexOfFirst { it.id == id }
    val side = order.indices.filter { order[it].side == order[from].side }
    val to = side.getOrNull(side.indexOf(from) + by) ?: return emptyList()
    order.add(to, order.removeAt(from))
    return order.mapIndexed { i, category -> look(category.id).copy(position = i) }
}

private fun LazyListScope.group(key: String, label: Int?, content: @Composable () -> Unit) = item(key = key) {
    SettingsGroup(label?.let { stringResource(it) }) { GroupCard { content() } }
}

private fun LazyListScope.categories(state: MoneyState, onOpen: (String) -> Unit, onAdd: (Boolean) -> Unit) {
    val own = state.data.custom.mapTo(HashSet()) { it.id }
    for (side in listOf(MoneyCategory.Side.Out, MoneyCategory.Side.In)) {
        group(side.name, if (side == MoneyCategory.Side.Out) R.string.money_side_out else R.string.money_side_in) {
            val context = LocalContext.current
            state.data.categories.filter { it.side == side }.forEachIndexed { i, category ->
                CardRow(
                    title = MoneyNames.category(context, category),
                    subtitle = when {
                        category.hidden -> stringResource(R.string.set_money_category_hidden)
                        !category.counts -> stringResource(R.string.set_money_category_uncounted)
                        category.id in own -> stringResource(R.string.set_money_category_own)
                        else -> null
                    },
                    leading = { MoneyTile(MoneyIcon.of(category)) },
                    trailing = { Chevron() },
                    onClick = { onOpen(category.id) },
                    divider = i > 0,
                )
            }
            CardRow(
                title = stringResource(R.string.money_category_add),
                leading = { IconTile(GlyphType.Plus, hue = 0.4f) },
                onClick = { onAdd(side == MoneyCategory.Side.In) },
                divider = true,
            )
        }
    }
}

private fun LazyListScope.rules(state: MoneyState, onStore: (suspend (MoneyStore) -> Unit) -> Unit) {
    val rules = state.data.rules.filter { it.kind != MoneyRule.Kind.Payee }
    group("rules", null) {
        val context = LocalContext.current
        if (rules.isEmpty()) CardRow(title = stringResource(R.string.set_money_rules_none), subtitle = stringResource(R.string.set_money_rules_none_detail))
        rules.forEachIndexed { i, rule ->
            val category = state.data.categories.firstOrNull { it.id == rule.category }
            // "account|sign|rials", see MoneyRule.amountKey.
            val amount = rule.key.split('|').takeIf { rule.kind == MoneyRule.Kind.Amount && it.size > 2 }
            val account = amount?.dropLast(2)?.joinToString("|")?.let { key -> state.book.accounts.firstOrNull { it.key == key } }
            val title = when {
                amount != null -> stringResource(
                    if (amount[amount.size - 2] == "+") R.string.set_money_rule_in else R.string.set_money_rule_out,
                    MoneyText.tomans(context, amount.last().toLongOrNull() ?: 0),
                )
                else -> state.contact(rule.key)?.title ?: rule.title ?: rule.key
            }
            CardRow(
                title = title,
                subtitle = listOfNotNull(
                    when {
                        rule.category == MoneyRule.ASK -> stringResource(R.string.money_contact_ask)
                        category != null -> stringResource(R.string.money_contact_always, MoneyNames.category(context, category))
                        else -> null
                    },
                    account?.let { MoneyNames.account(context, it, state.faces[it.bank]) },
                ).joinToString(" · ").ifEmpty { null },
                leading = { MoneyTile(category?.let(MoneyIcon::of) ?: MoneyIcon.Question) },
                trailing = {
                    GlyphButton(
                        GlyphType.Close,
                        label = stringResource(R.string.set_money_rule_remove, title),
                        onClick = { onStore { it.removeRule(rule.kind, rule.key) } },
                        bordered = false,
                    )
                },
                divider = i > 0,
            )
        }
    }
}

private fun LazyListScope.limits(state: MoneyState, now: Long, onOpen: (String) -> Unit) {
    val month = state.book.monthOf(now)
    group("limits", null) {
        val context = LocalContext.current
        state.data.categories.filter { it.side == MoneyCategory.Side.Out && it.counts && (!it.hidden || it.limitRials != null) }.forEachIndexed { i, category ->
            val limit = category.limitRials
            val spent = state.book.shares(month, business = false, category.id).sumOf { it.rials }
            Column {
                CardRow(
                    title = MoneyNames.category(context, category),
                    subtitle = when {
                        limit != null -> stringResource(R.string.set_money_limit_used, MoneyNames.money(context, spent), MoneyText.tomans(context, limit))
                        spent > 0 -> stringResource(R.string.set_money_limit_spent, MoneyText.tomans(context, spent))
                        else -> null
                    },
                    leading = { MoneyTile(MoneyIcon.of(category)) },
                    trailing = {
                        if (limit == null) Text(stringResource(R.string.set_money_limit_none), style = EssageTheme.typography.detail, color = EssageTheme.colors.contentMuted) else Chevron()
                    },
                    onClick = { onOpen(category.id) },
                    divider = i > 0,
                )
                if (limit != null) {
                    LimitMeter(spent, limit, Modifier.padding(start = 62.dp, end = EssageTheme.spacing.cardPadding, bottom = EssageTheme.spacing.m))
                }
            }
        }
    }
    item(key = "note") {
        Text(
            stringResource(R.string.set_money_limits_detail),
            style = EssageTheme.typography.detail,
            color = EssageTheme.colors.contentMuted,
            modifier = Modifier.padding(horizontal = EssageTheme.spacing.gutter + EssageTheme.spacing.xs, vertical = EssageTheme.spacing.m),
        )
    }
}

private fun LazyListScope.banks(state: MoneyState) = group("banks", null) {
    val context = LocalContext.current
    val found = state.book.accounts.groupingBy { it.bank }.eachCount()
    // The user's own banks first.
    Bank.entries.sortedByDescending { found[it] ?: 0 }.forEachIndexed { i, bank ->
        val name = stringResource(MoneyText.name(bank))
        val count = found[bank]
        CardRow(
            title = name,
            subtitle = when {
                // Nothing was read at all, say with Financials off.
                found.isEmpty() -> null
                count == null -> stringResource(R.string.set_money_bank_none)
                else -> pluralStringResource(R.plurals.set_money_bank_accounts, count, MoneyText.digits(context, count.toString()))
            },
            leading = { BankIcon(state.faces[bank] ?: BankFace(name)) },
            divider = i > 0,
            dividerInset = AccountTextStart,
        )
    }
}

@Composable
private fun LimitDialog(category: MoneyCategory, onDismiss: () -> Unit, onSave: (Long?) -> Unit) = NameDialog(
    title = MoneyNames.category(LocalContext.current, category),
    message = stringResource(R.string.set_money_limit_ask),
    placeholder = stringResource(R.string.set_money_limit_none),
    initial = category.limitRials?.let { (it / 10).toString() }.orEmpty(),
    mayBeBlank = true,
    number = true,
    onSave = { onSave(TomansField.rials(it).takeIf { rials -> rials > 0 }) },
    onDismiss = onDismiss,
)

/** One category: its name and picture, its place, whether it is offered, and the ways to be rid of it. */
@Composable
internal fun CategorySheet(category: MoneyCategory, data: MoneyData, onStore: (suspend (MoneyStore) -> Unit) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    val called = MoneyNames.category(context, category)
    val own = data.custom.any { it.id == category.id }
    val side = data.categories.filter { it.side == category.side }
    var name by rememberSaveable(category.id) { mutableStateOf(called) }
    var icon by rememberSaveable(category.id) { mutableStateOf(MoneyIcon.of(category).name) }
    var merging by rememberSaveable(category.id) { mutableStateOf(false) }
    var into by remember(category.id) { mutableStateOf<MoneyCategory?>(null) }
    var removing by rememberSaveable(category.id) { mutableStateOf(false) }
    Column(
        Modifier.imePadding().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.86f).dp).padding(top = spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
            Text(called, style = type.title)
            EssageTextField(value = name, onValueChange = { name = it.take(MAX_NAME) }, placeholder = stringResource(R.string.money_category_name), modifier = Modifier.fillMaxWidth())
            MoneyIcon.offered.chunked(6).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { one -> IconSquare(one, one.name == icon, Modifier.weight(1f)) { icon = one.name } }
                    repeat(6 - row.size) { Box(Modifier.weight(1f)) }
                }
            }
            GroupCard {
                val at = side.indexOfFirst { it.id == category.id }
                CardRow(
                    title = stringResource(R.string.set_money_category_place),
                    subtitle = stringResource(
                        R.string.set_money_category_place_at,
                        MoneyText.digits(context, (at + 1).toString()),
                        MoneyText.digits(context, side.size.toString()),
                    ),
                    trailing = {
                        Row {
                            GlyphButton(GlyphType.ChevronDown, stringResource(R.string.set_money_category_up), { onStore { it.setLooks(data.moved(category.id, -1)) } }, modifier = Modifier.graphicsLayer { rotationZ = 180f }, bordered = false, enabled = at > 0)
                            GlyphButton(GlyphType.ChevronDown, stringResource(R.string.set_money_category_down), { onStore { it.setLooks(data.moved(category.id, 1)) } }, bordered = false, enabled = at < side.lastIndex)
                        }
                    },
                )
                val offer: (Boolean) -> Unit = { on -> onStore { it.setLooks(listOf(data.look(category.id).copy(hidden = !on))) } }
                CardRow(
                    title = stringResource(R.string.set_money_category_offer),
                    subtitle = stringResource(R.string.set_money_category_offer_detail),
                    trailing = { EssageSwitch(checked = !category.hidden, onCheckedChange = offer) },
                    checked = !category.hidden,
                    onCheckedChange = offer,
                    divider = true,
                )
                CardRow(
                    title = stringResource(R.string.set_money_category_merge),
                    subtitle = stringResource(R.string.set_money_category_merge_detail),
                    trailing = { Chevron() },
                    onClick = { merging = !merging },
                    divider = true,
                )
                if (merging) {
                    side.filter { it.id != category.id && !it.hidden }.forEach { other ->
                        CardRow(
                            title = MoneyNames.category(context, other),
                            leading = { MoneyTile(MoneyIcon.of(other)) },
                            onClick = { into = other },
                            divider = true,
                        )
                    }
                }
                if (own) {
                    CardRow(
                        title = stringResource(R.string.set_money_category_remove, called),
                        titleColor = EssageTheme.colors.danger,
                        onClick = { removing = true },
                        divider = true,
                    )
                }
            }
        }
        EssageButton(
            text = stringResource(R.string.money_save),
            enabled = name.isNotBlank(),
            onClick = {
                val look = data.look(category.id)
                val next = look.copy(
                    name = if (name.trim() == called) look.name else name.trim(),
                    icon = if (icon == MoneyIcon.of(category).name) look.icon else icon,
                )
                if (next != look) onStore { it.setLooks(listOf(next)) }
                onDone()
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    into?.let { other ->
        val target = MoneyNames.category(context, other)
        ConfirmDialog(
            title = stringResource(R.string.set_money_category_merge_title, called, target),
            message = stringResource(R.string.set_money_category_merge_message, target),
            confirmLabel = stringResource(R.string.set_money_category_merge_confirm),
            onConfirm = {
                onStore { it.mergeCategory(category.id, other.id) }
                into = null
                onDone()
            },
            onDismiss = { into = null },
        )
    }
    if (removing) {
        ConfirmDialog(
            title = stringResource(R.string.set_money_category_remove, called),
            message = stringResource(R.string.set_money_category_remove_detail),
            confirmLabel = stringResource(R.string.set_money_category_remove_confirm),
            onConfirm = {
                onStore { it.removeCategory(category.id) }
                removing = false
                onDone()
            },
            onDismiss = { removing = false },
        )
    }
}

@Composable
private fun Square(chosen: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) = Box(
    modifier
        .clip(RoundedCornerShape(12.dp))
        .background(if (chosen) EssageTheme.colors.content else EssageTheme.colors.content.copy(alpha = 0.05f))
        .selectable(chosen, role = Role.RadioButton, onClick = onClick)
        .heightIn(min = 44.dp),
    contentAlignment = Alignment.Center,
) { content() }

@Composable
private fun IconSquare(icon: MoneyIcon, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(icon.label)
    Square(chosen, modifier.semantics { contentDescription = label }, onClick) {
        MoneyGlyph(icon, color = if (chosen) EssageTheme.colors.background else EssageTheme.colors.content)
    }
}

@Composable
internal fun DaySquare(day: String, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) = Square(chosen, modifier, onClick) {
    Text(day, style = EssageTheme.typography.body, color = if (chosen) EssageTheme.colors.background else EssageTheme.colors.content)
}
