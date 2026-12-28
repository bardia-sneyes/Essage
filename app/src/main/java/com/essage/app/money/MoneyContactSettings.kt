package com.essage.app.money

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.MoneyText
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.GroupCard
import com.essage.core.data.MoneyStore
import com.essage.core.designsystem.component.Glyph
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyRule

/** A shop or card as the book knows it: what its rule is kept under, and how the bank wrote it. */
internal data class MoneyPayee(val key: String, val shop: String?, val card: String?, val contact: String?, val title: String?, val count: Int, val rials: Long)

/** Every shop and card money went to, most used first. */
internal fun MoneyState.payees(): List<MoneyPayee> = book.entries.asSequence()
    .filter { !it.incoming }
    .mapNotNull { entry ->
        val key = MoneyRule.payeeKey(entry.payee, entry.card) ?: return@mapNotNull null
        val link = data.link(entry.payee, entry.card)
        Triple(link?.key ?: key, link, entry)
    }
    .groupBy { it.first }
    .map { (key, ones) ->
        val (_, link, entry) = ones.first()
        MoneyPayee(key, entry.payee, entry.card, link?.contact, link?.title, ones.size, ones.sumOf { it.third.rials })
    }
    .sortedByDescending { it.count }

/** What the settings of one conversation say about payments to it. [key] is the conversation's. */
internal class MoneyOfContact(val key: String, val title: String, val state: MoneyState) {
    val paid = state.book.paidTo(key, state.data)
    val rule: MoneyRule? = state.data.rule(MoneyRule.Kind.Contact, key)
    private val payees = state.payees()
    val linked: List<MoneyPayee> = payees.filter { it.contact == key }
    val others: List<MoneyPayee> = payees.filter { it.contact == null }

    /** [category] for every payment, [MoneyRule.ASK] to be asked each time, or null for the last one's label. */
    suspend fun setRule(store: MoneyStore, category: String?) {
        if (category == null) return store.removeRule(MoneyRule.Kind.Contact, key)
        // A card that comes up over another app looks at what is stored only, not at whose name a brand has.
        val links = state.data.rules.filter { it.kind == MoneyRule.Kind.Payee && it.contact == key }
        store.putRules(links + MoneyRule(MoneyRule.Kind.Contact, key, category, title = title))
    }

    suspend fun link(store: MoneyStore, payee: MoneyPayee) =
        store.putRules(listOf(MoneyRule(MoneyRule.Kind.Payee, payee.key, contact = key, title = payee.title)))

    /** Kept as "nobody's", or a brand's name would bring it back. */
    suspend fun unlink(store: MoneyStore, payee: MoneyPayee) =
        store.putRules(listOf(MoneyRule(MoneyRule.Kind.Payee, payee.key, contact = null, title = payee.title)))
}

@Composable
private fun MoneyPayee.called(): String = title ?: shop ?: card?.let { MoneyText.card(LocalContext.current, it) }.orEmpty()

/** Under a conversation's details: how payments to it are labelled, and which shops and cards are its. */
@Composable
internal fun MoneyContactCard(money: MoneyOfContact, onStore: (suspend (MoneyStore) -> Unit) -> Unit) {
    val context = LocalContext.current
    var choosing by rememberSaveable { mutableStateOf(false) }
    var linking by rememberSaveable { mutableStateOf(false) }
    val rule = money.rule?.category
    val named = money.state.data.categories.firstOrNull { it.id == rule }
    GroupCard {
        CardRow(
            title = stringResource(R.string.money_contact_label),
            subtitle = when {
                rule == MoneyRule.ASK -> stringResource(R.string.money_contact_ask)
                named != null -> stringResource(R.string.money_contact_always, MoneyNames.category(context, named))
                else -> stringResource(R.string.money_contact_last)
            },
            leading = { MoneyTile(named?.let(MoneyIcon::of) ?: MoneyIcon.Repeat) },
            trailing = { Chevron() },
            onClick = { choosing = true },
        )
        if (money.paid.isNotEmpty()) {
            CardRow(
                title = stringResource(R.string.money_contact_paid),
                subtitle = MoneyNames.times(context, money.paid.size) + " · " + MoneyText.tomans(context, money.paid.sumOf { it.rials }),
                leading = { MoneyTile(MoneyIcon.Chart) },
                divider = true,
            )
        }
        money.linked.forEach { payee ->
            val name = payee.called()
            CardRow(
                title = name,
                subtitle = MoneyNames.times(context, payee.count),
                leading = { MoneyTile(if (payee.shop != null) MoneyIcon.Shop else MoneyIcon.Card) },
                trailing = {
                    GlyphButton(
                        GlyphType.Close,
                        label = stringResource(R.string.money_contact_unlink, name),
                        onClick = { onStore { money.unlink(it, payee) } },
                        bordered = false,
                    )
                },
                divider = true,
            )
        }
        CardRow(
            title = stringResource(R.string.money_contact_link),
            subtitle = if (money.linked.isEmpty()) stringResource(R.string.money_contact_link_detail) else null,
            leading = { com.essage.app.ui.IconTile(GlyphType.Plus, hue = 0.3f) },
            onClick = { linking = true },
            divider = true,
        )
    }
    EssageSheetDialog(visible = choosing, onDismiss = { choosing = false }) {
        ContactRuleSheet(money) { category ->
            onStore { money.setRule(it, category) }
            choosing = false
        }
    }
    EssageSheetDialog(visible = linking, onDismiss = { linking = false }) {
        PayeeSheet(money.others) { payee ->
            onStore { money.link(it, payee) }
            linking = false
        }
    }
}

@Composable
internal fun ContactRuleSheet(money: MoneyOfContact, onPick: (String?) -> Unit) {
    val spacing = EssageTheme.spacing
    val rule = money.rule?.category
    Column(
        Modifier
            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.8f).dp)
            .verticalScroll(rememberScrollState())
            .padding(top = spacing.m),
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Text(stringResource(R.string.money_contact_label), style = EssageTheme.typography.title)
        GroupCard {
            listOf(null, MoneyRule.ASK).forEachIndexed { i, choice ->
                CardRow(
                    title = stringResource(if (choice == null) R.string.money_contact_last else R.string.money_contact_ask),
                    subtitle = stringResource(if (choice == null) R.string.money_contact_last_detail else R.string.money_contact_ask_detail),
                    leading = { MoneyTile(if (choice == null) MoneyIcon.Repeat else MoneyIcon.Question) },
                    trailing = if (rule == choice) ({ Glyph(GlyphType.Check, size = 18.dp) }) else null,
                    onClick = { onPick(choice) },
                    divider = i > 0,
                )
            }
        }
        Text(stringResource(R.string.money_contact_always_one), style = EssageTheme.typography.label, color = EssageTheme.colors.contentMuted)
        CategoryPicker(remember(money) { MoneyBooks.offered(false, money.state.data) }, chosen = setOfNotNull(rule), onPick = { c: MoneyCategory -> onPick(c.id) }, onNew = null)
    }
}

@Composable
private fun PayeeSheet(payees: List<MoneyPayee>, onPick: (MoneyPayee) -> Unit) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    Column(Modifier.padding(top = spacing.m), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Text(stringResource(R.string.money_contact_link), style = EssageTheme.typography.title)
        if (payees.isEmpty()) {
            Text(stringResource(R.string.money_contact_link_none), style = EssageTheme.typography.bodySmall, color = EssageTheme.colors.contentMuted)
        }
        LazyColumn(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.6f).dp)) {
            items(payees, key = { it.key }) { payee ->
                CardRow(
                    title = payee.called(),
                    subtitle = MoneyNames.times(context, payee.count) + " · " + MoneyText.tomans(context, payee.rials),
                    leading = { MoneyTile(if (payee.shop != null) MoneyIcon.Shop else MoneyIcon.Card) },
                    onClick = { onPick(payee) },
                )
            }
        }
    }
}
