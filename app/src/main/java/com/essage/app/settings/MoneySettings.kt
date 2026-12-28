package com.essage.app.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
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
import com.essage.app.money.MAX_NAME
import com.essage.app.money.MoneyIcon
import com.essage.app.money.MoneyNames
import com.essage.app.money.MoneyState
import com.essage.app.money.MoneyTile
import com.essage.app.money.Segments
import com.essage.app.ui.CardRow
import com.essage.app.ui.Chevron
import com.essage.app.ui.ConfirmDialog
import com.essage.app.ui.EssageDialog
import com.essage.app.ui.EssageSheetDialog
import com.essage.app.ui.GroupCard
import com.essage.core.designsystem.component.EssageButton
import com.essage.core.designsystem.component.EssageButtonStyle
import com.essage.core.designsystem.component.EssageSwitch
import com.essage.core.designsystem.component.EssageTextField
import com.essage.core.designsystem.component.GlyphType
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.intelligence.MoneyAccount
import com.essage.core.intelligence.MoneyRule

/**
 * Settings > Financials: the switch, what it asks about, the accounts it found, labels, how months
 * are counted, and the data itself. Off, only the switch and the banks it could read are left.
 */
@Composable
internal fun moneyGroups(settings: AppSettings, actions: SettingsActions, money: MoneyState?): List<PageGroup> {
    val onUpdate = actions.onUpdate
    val switch = PageGroup("money", null, setOf("money")) {
        SwitchCardRow(
            key = "money",
            title = stringResource(R.string.set_money),
            detail = stringResource(R.string.set_money_detail),
            glyph = GlyphType.Wallet,
            hue = 0.2f,
            checked = settings.money,
            onCheckedChange = { on -> onUpdate { it.copy(money = on) } },
        )
    }
    val banks: @Composable (Boolean) -> Unit = { divider ->
        LinkRow("money_banks", MoneyIcon.Bank, R.string.set_money_banks, stringResource(R.string.set_money_banks_detail), divider) { actions.onOpenMoneyPage(MoneyPage.Banks) }
    }
    if (!settings.money) return listOf(switch, PageGroup("money-banks", null, setOf("money_banks")) { banks(false) })
    return listOf(
        switch,
        PageGroup("money-ask", stringResource(R.string.set_money_asking), setOf("money_minimum", "money_deposit_minimum", "money_ask_on_card", "money_ask_at_unlock")) {
            AskingRows(settings, onUpdate)
        },
        PageGroup("money-accounts", stringResource(R.string.set_money_accounts), setOf("money_accounts")) { AccountRows(money, actions) },
        PageGroup("money-labels", stringResource(R.string.set_money_labels), setOf("money_categories", "money_rules", "money_limits")) {
            val context = LocalContext.current
            fun digits(count: Int) = MoneyText.digits(context, count.toString())
            val data = money?.data
            LinkRow("money_categories", MoneyIcon.Bag, R.string.set_money_categories, stringResource(R.string.set_money_categories_detail)) { actions.onOpenMoneyPage(MoneyPage.Categories) }
            val rules = data?.rules.orEmpty().count { it.kind != MoneyRule.Kind.Payee }
            LinkRow(
                "money_rules",
                MoneyIcon.Repeat,
                R.string.set_money_rules,
                if (rules == 0) stringResource(R.string.set_money_rules_detail) else pluralStringResource(R.plurals.set_money_rules_count, rules, digits(rules)),
                divider = true,
            ) { actions.onOpenMoneyPage(MoneyPage.Rules) }
            val limits = data?.categories.orEmpty().count { it.limitRials != null }
            LinkRow(
                "money_limits",
                MoneyIcon.Limit,
                R.string.set_money_limits,
                if (limits == 0) stringResource(R.string.set_money_limits_none) else pluralStringResource(R.plurals.set_money_limits_count, limits, digits(limits)),
                divider = true,
            ) { actions.onOpenMoneyPage(MoneyPage.Limits) }
        },
        PageGroup("money-counting", stringResource(R.string.set_money_counting), setOf("money_month_start", "money_count_people", "money_auto_sales")) {
            CountingRows(settings, onUpdate)
        },
        PageGroup("money-data", stringResource(R.string.set_money_data), setOf("money_export", "money_clear", "money_banks")) {
            var clearing by rememberSaveable { mutableStateOf(false) }
            LinkRow("money_export", MoneyIcon.Down, R.string.set_money_export, stringResource(R.string.set_money_export_detail)) { actions.onExportMoney() }
            banks(true)
            CardRow(
                title = stringResource(R.string.set_money_clear),
                subtitle = stringResource(R.string.set_money_clear_detail),
                modifier = Modifier.rowFlash("money_clear"),
                leading = { com.essage.app.ui.IconTile(GlyphType.Trash, danger = true) },
                titleColor = EssageTheme.colors.danger,
                onClick = { clearing = true },
                divider = true,
            )
            if (clearing) {
                ConfirmDialog(
                    title = stringResource(R.string.set_money_clear_title),
                    message = stringResource(R.string.set_money_clear_message),
                    confirmLabel = stringResource(R.string.set_money_clear_confirm),
                    onConfirm = {
                        actions.onMoneyStore { it.clearLabels() }
                        clearing = false
                    },
                    onDismiss = { clearing = false },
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

/** A row that leads somewhere else. */
@Composable
private fun LinkRow(key: String, icon: MoneyIcon, title: Int, detail: String, divider: Boolean = false, onClick: () -> Unit) = CardRow(
    title = stringResource(title),
    subtitle = detail,
    modifier = Modifier.rowFlash(key),
    leading = { MoneyTile(icon) },
    trailing = { Chevron() },
    onClick = onClick,
    divider = divider,
)

@Composable
private fun SwitchRow(key: String, icon: MoneyIcon, title: Int, detail: Int, checked: Boolean, onChange: (Boolean) -> Unit) = CardRow(
    title = stringResource(title),
    subtitle = stringResource(detail),
    modifier = Modifier.rowFlash(key),
    leading = { MoneyTile(icon) },
    trailing = { EssageSwitch(checked = checked, onCheckedChange = onChange) },
    checked = checked,
    onCheckedChange = onChange,
    divider = true,
)

@Composable
private fun AskingRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val options = BankMinimum.entries.map { it to bankMinimumLabel(it) }
    ChoiceCardRow(
        key = "money_minimum",
        title = stringResource(R.string.set_money_minimum),
        detail = stringResource(R.string.set_money_minimum_detail),
        glyph = GlyphType.Checklist,
        hue = 0.3f,
        options = options,
        selected = settings.moneyMinimum,
        onSelect = { choice -> onUpdate { it.copy(moneyMinimum = choice) } },
    )
    ChoiceCardRow(
        key = "money_deposit_minimum",
        title = stringResource(R.string.set_money_deposit_minimum),
        detail = stringResource(R.string.set_money_deposit_minimum_detail),
        glyph = GlyphType.Checklist,
        hue = 0.3f,
        options = options,
        selected = settings.moneyDepositMinimum,
        onSelect = { choice -> onUpdate { it.copy(moneyDepositMinimum = choice) } },
        divider = true,
    )
    SwitchRow("money_ask_on_card", MoneyIcon.Card, R.string.set_money_ask_on_card, R.string.set_money_ask_on_card_detail, settings.moneyAskOnCard) { on ->
        onUpdate { it.copy(moneyAskOnCard = on) }
    }
    SwitchRow("money_ask_at_unlock", MoneyIcon.Bell, R.string.set_money_ask_at_unlock, R.string.set_money_ask_at_unlock_detail, settings.moneyAskAtUnlock) { on ->
        onUpdate { it.copy(moneyAskAtUnlock = on) }
    }
}

@Composable
private fun CountingRows(settings: AppSettings, onUpdate: ((AppSettings) -> AppSettings) -> Unit) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    LinkRow(
        "money_month_start",
        MoneyIcon.Calendar,
        R.string.set_money_month_start,
        stringResource(R.string.set_money_month_start_day, MoneyText.digits(context, settings.moneyMonthStart.toString())),
    ) { picking = true }
    SwitchRow("money_count_people", MoneyIcon.Person, R.string.set_money_count_people, R.string.set_money_count_people_detail, settings.moneyCountPeople) { on ->
        onUpdate { it.copy(moneyCountPeople = on) }
    }
    SwitchRow("money_auto_sales", MoneyIcon.Shop, R.string.set_money_auto_sales, R.string.set_money_auto_sales_detail, settings.moneyAutoSales) { on ->
        onUpdate { it.copy(moneyAutoSales = on) }
    }
    if (picking) {
        MonthStartDialog(settings.moneyMonthStart, onDismiss = { picking = false }) { day ->
            onUpdate { it.copy(moneyMonthStart = day) }
            picking = false
        }
    }
}

/** Any day every Persian month has a week after: 1 to 28. */
@Composable
internal fun MonthStartDialog(chosen: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val context = LocalContext.current
    EssageDialog(
        title = stringResource(R.string.set_money_month_start),
        message = stringResource(R.string.set_money_month_start_detail),
        onDismiss = onDismiss,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..28).chunked(7).forEach { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        week.forEach { day -> DaySquare(MoneyText.digits(context, day.toString()), day == chosen, Modifier.weight(1f)) { onPick(day) } }
                    }
                }
            }
        },
    ) { EssageButton(text = stringResource(R.string.inbox_cancel), onClick = onDismiss, style = EssageButtonStyle.Outline) }
}

@Composable
private fun AccountRows(money: MoneyState?, actions: SettingsActions) {
    val context = LocalContext.current
    val flash = Modifier.rowFlash("money_accounts")
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val accounts = money?.book?.accounts.orEmpty()
    when {
        money == null -> CardRow(title = stringResource(R.string.set_money_accounts_reading), modifier = flash)
        accounts.isEmpty() -> CardRow(
            title = stringResource(R.string.set_money_accounts_none),
            subtitle = stringResource(R.string.set_money_accounts_none_detail),
            modifier = flash,
        )
        else -> accounts.forEachIndexed { i, account ->
            val face = money.faces[account.bank]
            CardRow(
                title = MoneyNames.account(context, account, face),
                subtitle = if (account.settles && !account.business) {
                    stringResource(R.string.set_money_account_settles)
                } else {
                    listOfNotNull(
                        account.name?.let { MoneyNames.bankAccount(context, account, face) },
                        stringResource(if (account.business) R.string.money_business else R.string.money_personal),
                        if (account.leftOut) stringResource(R.string.set_money_account_left_out) else null,
                    ).joinToString(" · ")
                },
                modifier = flash,
                leading = { BankIcon(face ?: BankFace(stringResource(MoneyText.name(account.bank)))) },
                trailing = { Chevron() },
                onClick = { open = account.key },
                divider = i > 0,
                dividerInset = AccountTextStart,
            )
        }
    }
    val account = accounts.firstOrNull { it.key == open }
    var shown by remember { mutableStateOf(account) }
    if (account != null) shown = account
    EssageSheetDialog(visible = account != null, onDismiss = { open = null }) {
        val one = shown ?: return@EssageSheetDialog
        AccountSheet(one, money?.faces?.get(one.bank)) { name, business, leftOut ->
            actions.onMoneyStore { store ->
                if (name != one.name.orEmpty()) store.nameAccount(one.key, name)
                if (business != one.business) store.setBusiness(one.key, business)
                if (leftOut != one.leftOut) store.leaveOut(one.key, leftOut)
            }
            open = null
        }
    }
}

/** What the user calls an account, whose it is, and whether it counts. */
@Composable
internal fun AccountSheet(account: MoneyAccount, face: BankFace?, onSave: (name: String, business: Boolean, leftOut: Boolean) -> Unit) {
    val context = LocalContext.current
    val spacing = EssageTheme.spacing
    val type = EssageTheme.typography
    var name by rememberSaveable(account.key) { mutableStateOf(account.name.orEmpty()) }
    var business by rememberSaveable(account.key) { mutableStateOf(account.business) }
    var leftOut by rememberSaveable(account.key) { mutableStateOf(account.leftOut) }
    Column(Modifier.imePadding().padding(top = spacing.m), verticalArrangement = Arrangement.spacedBy(spacing.m)) {
        Text(MoneyNames.bankAccount(context, account, face), style = type.title)
        Text(
            pluralStringResource(R.plurals.set_money_account_movements, account.movements, MoneyText.digits(context, account.movements.toString())),
            style = type.detail,
            color = EssageTheme.colors.contentMuted,
        )
        EssageTextField(
            value = name,
            onValueChange = { name = it.take(MAX_NAME) },
            placeholder = stringResource(R.string.set_money_account_name),
            modifier = Modifier.fillMaxWidth(),
        )
        Segments(listOf(false to stringResource(R.string.money_personal), true to stringResource(R.string.money_business)), business, { business = it })
        if (account.settles && !business) {
            Text(stringResource(R.string.set_money_account_settles), style = type.detail, color = EssageTheme.colors.contentMuted)
        }
        GroupCard {
            CardRow(
                title = stringResource(R.string.set_money_account_counts),
                subtitle = stringResource(R.string.set_money_account_counts_detail),
                trailing = { EssageSwitch(checked = !leftOut, onCheckedChange = { leftOut = !it }) },
                checked = !leftOut,
                onCheckedChange = { leftOut = !it },
            )
        }
        EssageButton(text = stringResource(R.string.money_save), onClick = { onSave(name.trim(), business, leftOut) }, modifier = Modifier.fillMaxWidth())
    }
}

/** Under the text beside a 40dp bank icon. */
internal val AccountTextStart = 16.dp + 40.dp + 12.dp
