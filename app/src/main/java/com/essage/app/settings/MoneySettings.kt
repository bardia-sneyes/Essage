package com.essage.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.BankIcon
import com.essage.app.bank.MoneyText
import com.essage.app.money.AddCategoryDialog
import com.essage.app.money.MoneyNames
import com.essage.app.money.MoneyState
import com.essage.app.ui.CardRow
import com.essage.app.ui.ConfirmDialog
import com.essage.core.designsystem.component.GlyphButton
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.component.Tag
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.MoneyAccount
import com.essage.core.intelligence.MoneyCategory
import com.essage.app.ui.IconTile

/** Settings > Money: the switch, from which amount it asks, the accounts it found, the banks it can read. */
@Composable
internal fun moneyGroups(settings: AppSettings, actions: SettingsActions, money: MoneyState?): List<PageGroup> {
    val onUpdate = actions.onUpdate
    val accounts = money?.book?.accounts.orEmpty()
    return listOfNotNull(
        PageGroup("money", null, setOf("money", "money_minimum")) {
            SwitchCardRow(
                key = "money",
                title = stringResource(R.string.set_money),
                detail = stringResource(R.string.set_money_detail),
                glyph = GlyphType.Wallet,
                hue = 0.2f,
                checked = settings.money,
                onCheckedChange = { on -> onUpdate { it.copy(money = on) } },
            )
            if (settings.money) {
                ChoiceCardRow(
                    key = "money_minimum",
                    title = stringResource(R.string.set_money_minimum),
                    detail = stringResource(R.string.set_money_minimum_detail),
                    glyph = GlyphType.Checklist,
                    hue = 0.3f,
                    options = BankMinimum.entries.map { it to bankMinimumLabel(it) },
                    selected = settings.moneyMinimum,
                    onSelect = { choice -> onUpdate { it.copy(moneyMinimum = choice) } },
                    divider = true,
                )
            }
        },
        if (settings.money) {
            PageGroup("money-accounts", stringResource(R.string.set_money_accounts), setOf("money_accounts")) {
                when {
                    money == null -> CardRow(title = stringResource(R.string.set_money_accounts_reading), modifier = Modifier.rowFlash("money_accounts"))
                    accounts.isEmpty() -> CardRow(
                        title = stringResource(R.string.set_money_accounts_none),
                        subtitle = stringResource(R.string.set_money_accounts_none_detail),
                        modifier = Modifier.rowFlash("money_accounts"),
                    )
                    else -> accounts.forEachIndexed { i, account ->
                        AccountRow(account, money.faces[account.bank], divider = i > 0) { actions.onSetBusiness(account.key, it) }
                    }
                }
            }
        } else {
            null
        },
        if (settings.money) {
            PageGroup("money-categories", stringResource(R.string.set_money_categories), setOf("money_categories")) {
                OwnCategories(money?.data?.custom.orEmpty(), actions)
            }
        } else {
            null
        },
        PageGroup("money-banks", stringResource(R.string.set_money_banks), setOf("money_banks")) {
            val context = LocalContext.current
            val found = accounts.groupingBy { it.bank }.eachCount()
            // The user's own banks first.
            Bank.entries.sortedByDescending { found[it] ?: 0 }.forEachIndexed { i, bank ->
                val name = stringResource(MoneyText.name(bank))
                val count = found[bank]
                CardRow(
                    title = name,
                    subtitle = when {
                        money == null || !settings.money -> null
                        count == null -> stringResource(R.string.set_money_bank_none)
                        else -> pluralStringResource(R.plurals.set_money_bank_accounts, count, MoneyText.digits(context, count.toString()))
                    },
                    modifier = if (i == 0) Modifier.rowFlash("money_banks") else Modifier,
                    leading = { BankIcon(money?.faces?.get(bank) ?: BankFace(name)) },
                    divider = i > 0,
                    dividerInset = AccountTextStart,
                )
            }
        },
        PageGroup("money-note", null, card = false) {
            Text(
                stringResource(if (settings.oldMessagesAutoDelete == OldMessagesAutoDelete.Off) R.string.set_money_note else R.string.set_money_note_deleting),
                style = EssageTheme.typography.detail,
                color = EssageTheme.colors.contentMuted,
                modifier = Modifier.padding(horizontal = EssageTheme.spacing.xs),
            )
        },
    )
}

/** One account Essage found in the texts, and whose it is. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountRow(account: MoneyAccount, face: BankFace?, divider: Boolean, onBusiness: (Boolean) -> Unit) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val texts = pluralStringResource(R.plurals.set_money_account_movements, account.movements, MoneyText.digits(context, account.movements.toString()))
    Column(Modifier.rowFlash("money_accounts")) {
        CardRow(
            title = MoneyNames.account(context, account, face),
            subtitle = if (account.settles && !account.business) stringResource(R.string.set_money_account_settles) else texts,
            leading = { BankIcon(face ?: BankFace(stringResource(MoneyText.name(account.bank)))) },
            divider = divider,
            dividerInset = AccountTextStart,
        )
        FlowRow(
            Modifier.padding(start = AccountTextStart, end = spacing.cardPadding, bottom = spacing.cardPadding),
            horizontalArrangement = Arrangement.spacedBy(spacing.chipGap),
        ) {
            Tag(stringResource(R.string.money_personal), selected = !account.business, onClick = { onBusiness(false) })
            Tag(stringResource(R.string.money_business), selected = account.business, onClick = { onBusiness(true) })
        }
    }
}

@Composable
private fun OwnCategories(custom: List<MoneyCategory>, actions: SettingsActions) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<MoneyCategory?>(null) }
    custom.forEachIndexed { i, category ->
        val name = category.name.orEmpty()
        CardRow(
            title = name,
            subtitle = stringResource(if (category.side == MoneyCategory.Side.In) R.string.money_side_in else R.string.money_side_out),
            trailing = {
                GlyphButton(GlyphType.Close, label = stringResource(R.string.set_money_category_remove, name), onClick = { removing = category }, bordered = false)
            },
            divider = i > 0,
        )
    }
    CardRow(
        title = stringResource(R.string.money_category_add),
        subtitle = if (custom.isEmpty()) stringResource(R.string.set_money_categories_detail) else null,
        modifier = Modifier.rowFlash("money_categories"),
        leading = { IconTile(GlyphType.Plus, hue = 0.4f) },
        onClick = { adding = true },
        divider = custom.isNotEmpty(),
    )
    if (adding) {
        AddCategoryDialog(
            incoming = null,
            onAdd = { name, incoming ->
                actions.onAddCategory(name, incoming)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
    removing?.let { category ->
        ConfirmDialog(
            title = stringResource(R.string.set_money_category_remove, category.name.orEmpty()),
            message = stringResource(R.string.set_money_category_remove_detail),
            confirmLabel = stringResource(R.string.set_money_category_remove_confirm),
            onConfirm = {
                actions.onRemoveCategory(category.id)
                removing = null
            },
            onDismiss = { removing = null },
        )
    }
}

/** Under the text beside a 40dp bank icon. */
private val AccountTextStart = 16.dp + 40.dp + 12.dp
