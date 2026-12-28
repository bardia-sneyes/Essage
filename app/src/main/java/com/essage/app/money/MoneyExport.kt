package com.essage.app.money

import android.content.Context
import com.essage.app.R
import com.essage.app.bank.MoneyText
import com.essage.core.intelligence.SolarHijri
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The money book as a table for Excel: one line for each share of each movement, newest first. */
internal object MoneyExport {
    const val TYPE = "text/csv"

    fun csv(context: Context, state: MoneyState, zone: ZoneId = ZoneId.systemDefault()): String {
        val header = context.resources.getStringArray(R.array.money_export_columns).toList()
        val accounts = state.book.accounts.associateBy { it.key }
        val lines = state.book.entries.sortedByDescending { it.atMillis }.flatMap { entry ->
            val at = Instant.ofEpochMilli(entry.atMillis).atZone(zone)
            val day = SolarHijri.of(at.toLocalDate())
            val face = state.face(entry)
            val account = accounts[entry.account]
            entry.shares.map { share ->
                listOf(
                    String.format(Locale.ROOT, "%04d/%02d/%02d", day.year, day.month, day.day),
                    at.toLocalDate().toString(),
                    String.format(Locale.ROOT, "%02d:%02d", at.hour, at.minute),
                    text(face?.name ?: context.getString(MoneyText.name(entry.movement.bank))),
                    text(account?.name ?: account?.number.orEmpty()),
                    context.getString(if (entry.incoming) R.string.money_export_in else R.string.money_export_out),
                    tomans(share.rials),
                    text(share.category?.let { MoneyNames.category(context, it) }.orEmpty()),
                    text(entry.who ?: entry.payee.orEmpty()),
                    text(entry.card?.let(com.essage.core.intelligence.BankCard::written).orEmpty()),
                    context.getString(if (state.book.isBusiness(entry)) R.string.money_business else R.string.money_personal),
                    text(entry.note.orEmpty()),
                    entry.movement.balance?.let(::tomans).orEmpty(),
                )
            }
        }
        // The mark at the start tells Excel the letters are UTF-8.
        return (listOf(header) + lines).joinToString("\r\n", prefix = "\uFEFF", postfix = "\r\n") { line -> line.joinToString(",", transform = ::quoted) }
    }

    private fun tomans(rials: Long): String = BigDecimal.valueOf(rials, 1).stripTrailingZeros().toPlainString()

    /** Words from texts and from the user: one that starts like a formula must not run as one. */
    private fun text(value: String): String = if (value.trimStart().firstOrNull() in FORMULA || value.firstOrNull() in CONTROL) "'$value" else value

    private fun quoted(field: String): String =
        if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + field.replace("\"", "\"\"") + "\"" else field

    private val FORMULA = setOf('=', '+', '-', '@')
    private val CONTROL = setOf('\t', '\r', '\n')
}
