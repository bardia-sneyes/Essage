package com.essage.app.money

import android.content.Context
import com.essage.app.R
import com.essage.app.bank.BankFace
import com.essage.app.bank.MoneyText
import com.essage.app.util.TimeFormat
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.MoneyAccount
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyGroup
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.ShortMoney
import com.essage.core.intelligence.SolarHijri
import java.time.LocalDate

/** What the Financials screens call things, in the app's language. */
internal object MoneyNames {
    /** A built-in category in the app's language; the user's own as they wrote it. */
    fun category(context: Context, category: MoneyCategory): String = category.name ?: context.getString(
        when (category.id) {
            "groceries" -> R.string.money_cat_groceries
            "eating_out" -> R.string.money_cat_eating_out
            "shopping" -> R.string.money_cat_shopping
            "transport" -> R.string.money_cat_transport
            "home" -> R.string.money_cat_home
            MoneyCategory.BILLS -> R.string.money_cat_bills
            "health" -> R.string.money_cat_health
            "fun" -> R.string.money_cat_fun
            MoneyCategory.PEOPLE -> R.string.money_cat_people
            MoneyCategory.FEES -> R.string.money_cat_fees
            "salary" -> R.string.money_cat_salary
            MoneyCategory.SALES -> R.string.money_cat_sales
            "paid_back" -> R.string.money_cat_paid_back
            MoneyCategory.INTEREST -> R.string.money_cat_interest
            "other_in" -> R.string.money_cat_other_in
            MoneyCategory.OWN -> R.string.money_cat_own
            else -> R.string.money_group_unknown
        },
    )

    fun group(context: Context, id: String, categories: List<MoneyCategory>): String = when (id) {
        MoneyGroup.SMALL -> context.getString(R.string.money_group_small)
        MoneyGroup.PURCHASES -> context.getString(R.string.money_group_purchases)
        MoneyGroup.UNKNOWN -> context.getString(R.string.money_group_unknown)
        MoneyGroup.DEPOSITS -> context.getString(R.string.money_group_deposits)
        else -> categories.firstOrNull { it.id == id }?.let { category(context, it) } ?: context.getString(R.string.money_group_unknown)
    }

    /** "Azar 1405", "آذر ۱۴۰۵". */
    fun month(context: Context, month: MoneyMonth): String = monthName(context, month) + " " + MoneyText.digits(context, month.year.toString())

    fun monthName(context: Context, month: MoneyMonth): String = monthNames(context)[month.month - 1]

    /** "Barg Bookstore", "Sent to card 6037 99•• •••• 1214", or what the bank calls it. */
    fun title(context: Context, entry: MoneyEntry): String {
        val payee = entry.who ?: entry.payee
        val card = entry.card
        return when {
            payee != null -> payee
            card != null -> context.getString(R.string.bank_sent_to_card, MoneyText.card(context, card))
            else -> kind(context, entry)
        }
    }

    /** What the bank calls it: "Card purchase". */
    fun kind(context: Context, entry: MoneyEntry): String = context.getString(
        when (entry.movement.kind) {
            BankMovement.Kind.Purchase -> R.string.bank_purchase
            BankMovement.Kind.Transfer -> if (entry.incoming) R.string.bank_transfer_in else R.string.bank_transfer
            BankMovement.Kind.Bill -> R.string.bank_bill
            BankMovement.Kind.Fee -> R.string.bank_fee
            BankMovement.Kind.Interest -> R.string.bank_interest
            BankMovement.Kind.Other -> if (entry.incoming) R.string.bank_deposit else R.string.bank_withdrawal
        },
    )

    /** "4 times", "۴ بار". */
    fun times(context: Context, count: Int): String =
        context.resources.getQuantityString(R.plurals.money_movements, count, MoneyText.digits(context, count.toString()))

    /** "44%", "۴۴٪"; never "0%" of something. */
    fun percent(context: Context, part: Long, whole: Long): String {
        val percent = if (whole <= 0) 0 else Math.round(part * 100.0 / whole)
        val number = if (percent == 0L && part > 0) "<1" else percent.toString()
        return if (MoneyText.isPersian(context)) MoneyText.digits(context, number.removePrefix("<")) + "٪" else "$number%"
    }

    fun money(context: Context, rials: Long): String = MoneyText.short(context, ShortMoney.amount(rials))

    /** "22 Azar". */
    fun date(context: Context, date: LocalDate): String {
        val day = SolarHijri.of(date)
        return MoneyText.digits(context, day.day.toString()) + " " + monthNames(context)[day.month - 1]
    }

    private fun monthNames(context: Context) = context.resources.getStringArray(R.array.money_months)

    /** "Yesterday 20:14 · Saman Bank". */
    fun whenAndWhere(context: Context, entry: MoneyEntry, face: BankFace?, now: Long): String =
        "${day(context, entry.atMillis, now)} · ${face?.name ?: context.getString(MoneyText.name(entry.movement.bank))}"

    fun day(context: Context, millis: Long, now: Long): String =
        MoneyText.digits(context, TimeFormat.dayLabel(millis, now)) + " " + MoneyText.digits(context, TimeFormat.clock(millis))

    /** "−1.24M", "+20M". The sign stays on the number's left in Persian too. */
    fun signed(context: Context, incoming: Boolean, rials: Long, exact: Boolean = false): String {
        val sign = if (incoming) "+" else "−"
        val money = ShortMoney.amount(rials)
        val number = if (exact) MoneyText.exact(context, rials) else MoneyText.digits(context, money.number)
        val whole = if (exact) MoneyText.exactTomans(context, rials) else MoneyText.short(context, money)
        return whole.replaceFirst(number, LTR + sign + number + END)
    }

    /** The user's name for it, else "Saman Bank •• 3301", or only the bank when it never says which account. */
    fun account(context: Context, account: MoneyAccount, face: BankFace?): String = account.name ?: bankAccount(context, account, face)

    fun bankAccount(context: Context, account: MoneyAccount, face: BankFace?): String {
        val name = face?.name ?: context.getString(MoneyText.name(account.bank))
        val ending = ending(account) ?: return name
        return context.getString(R.string.bank_account_ending, name, MoneyText.digits(context, ending))
    }

    fun ending(account: MoneyAccount): String? = account.number.filter(Char::isDigit).takeLast(4).ifEmpty { null }

    /** Around what reads left to right whatever is beside it. */
    private const val LTR = "\u2066"
    private const val END = "\u2069"
}
