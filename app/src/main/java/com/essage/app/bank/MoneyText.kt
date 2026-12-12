package com.essage.app.bank

import android.content.Context
import androidx.annotation.StringRes
import com.essage.app.R
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.ShortMoney

/** [ShortMoney] and what surrounds it, in the app's language; with the app in Persian, in Persian digits too. */
internal object MoneyText {
    /** "1.24M", "1.24 میلیون". */
    fun short(context: Context, money: ShortMoney): String = context.getString(
        when (money.unit) {
            ShortMoney.Unit.One -> R.string.bank_short_one
            ShortMoney.Unit.Thousand -> R.string.bank_short_thousand
            ShortMoney.Unit.Million -> R.string.bank_short_million
            ShortMoney.Unit.Billion -> R.string.bank_short_billion
        },
        digits(context, money.number),
    )

    /** "1.24M Tomans". */
    fun tomans(context: Context, rials: Long): String = context.getString(R.string.bank_tomans, short(context, ShortMoney.amount(rials)))

    /** "1,240,000 Tomans", for a tap and for screen readers. */
    fun exactTomans(context: Context, rials: Long): String = context.getString(R.string.bank_tomans, exact(context, rials))

    /** "1,240,000", "۱٬۲۴۰٬۰۰۰". */
    fun exact(context: Context, rials: Long): String = digits(context, ShortMoney.exact(rials))

    fun isPersian(context: Context): Boolean = context.resources.configuration.locales[0].language == "fa"

    /**
     * [number] as the app's language writes it: "1.24" is "۱٫۲۴" in Persian. For amounts and counts;
     * a one-time code keeps the digits it is typed with.
     */
    fun digits(context: Context, number: String): String {
        if (!isPersian(context)) return number
        return buildString(number.length) {
            number.forEach { c ->
                append(
                    when (c) {
                        in '0'..'9' -> '۰' + (c - '0')
                        '.' -> '٫'
                        ',' -> '٬'
                        else -> c
                    },
                )
            }
        }
    }

    /** What sticks to the big number: "M" in English, nothing in Persian. */
    @StringRes
    fun suffix(unit: ShortMoney.Unit): Int = when (unit) {
        ShortMoney.Unit.One -> R.string.bank_suffix_one
        ShortMoney.Unit.Thousand -> R.string.bank_suffix_thousand
        ShortMoney.Unit.Million -> R.string.bank_suffix_million
        ShortMoney.Unit.Billion -> R.string.bank_suffix_billion
    }

    /** The word after the big number: "میلیون" in Persian, nothing in English. */
    fun scale(context: Context, unit: ShortMoney.Unit): String = when (unit) {
        ShortMoney.Unit.One -> ""
        ShortMoney.Unit.Thousand -> context.getString(R.string.bank_scale_thousand)
        ShortMoney.Unit.Million -> context.getString(R.string.bank_scale_million)
        ShortMoney.Unit.Billion -> context.getString(R.string.bank_scale_billion)
    }

    /** A balance before and after: "18.6M" and "17.3M", but "۱۸٫۶" and "۱۷٫۳ میلیون", saying the word once. */
    fun balances(context: Context, before: Long, after: Long): Pair<String, String> {
        val (a, b) = ShortMoney.balances(before, after)
        val once = a.unit == b.unit && scale(context, a.unit).isNotEmpty()
        return (if (once) digits(context, a.number) else short(context, a)) to short(context, b)
    }

    /** The line under the bank's name. */
    fun caption(context: Context, card: MoneyCard.Movement): String = when {
        card.payee != null -> context.getString(R.string.bank_paid_to, card.payee)
        card.card != null -> context.getString(R.string.bank_sent_to_card, digits(context, card.card))
        else -> context.getString(
            when (card.kind) {
                BankMovement.Kind.Purchase -> R.string.bank_purchase
                BankMovement.Kind.Transfer -> if (card.incoming) R.string.bank_transfer_in else R.string.bank_transfer
                BankMovement.Kind.Bill -> R.string.bank_bill
                BankMovement.Kind.Fee -> R.string.bank_fee
                BankMovement.Kind.Interest -> R.string.bank_interest
                BankMovement.Kind.Other -> if (card.incoming) R.string.bank_deposit else R.string.bank_withdrawal
            },
        )
    }

    @StringRes
    fun name(bank: Bank): Int = when (bank) {
        Bank.Saman -> R.string.bank_name_saman
        Bank.Mellat -> R.string.bank_name_mellat
        Bank.Pasargad -> R.string.bank_name_pasargad
        Bank.Melli -> R.string.bank_name_melli
        Bank.Sepah -> R.string.bank_name_sepah
        Bank.Saderat -> R.string.bank_name_saderat
        Bank.Tejarat -> R.string.bank_name_tejarat
        Bank.Maskan -> R.string.bank_name_maskan
        Bank.Refah -> R.string.bank_name_refah
        Bank.Blu -> R.string.bank_name_blu
        Bank.Resalat -> R.string.bank_name_resalat
        Bank.EghtesadNovin -> R.string.bank_name_eghtesad_novin
        Bank.Khavarmianeh -> R.string.bank_name_khavarmianeh
    }
}
