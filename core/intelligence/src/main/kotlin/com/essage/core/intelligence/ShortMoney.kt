package com.essage.core.intelligence

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Money short enough to read at a glance: 45K, 1.24M, 20M. Takes rials and speaks tomans (ten
 * rials), the way people in Iran say prices. The unit is kept apart from the number so it can be
 * written in the app's language.
 */
data class ShortMoney(val number: String, val unit: Unit) {
    enum class Unit(internal val tomans: Long) { One(1), Thousand(1_000), Million(1_000_000), Billion(1_000_000_000) }

    companion object {
        /** An amount, to the nearest two decimals, without trailing zeros. */
        fun amount(rials: Long): ShortMoney {
            val unit = unitOf(rials)
            val rounded = short(rials, unit, decimals = 2, RoundingMode.HALF_UP)
            // 999,999 rounds up to 1M, not to 1000K.
            val next = Unit.entries.getOrNull(unit.ordinal + 1)
            val crossed = next != null && BigDecimal(rounded.number).abs() >= BigDecimal(next.tomans / unit.tomans)
            return if (crossed) short(rials, next!!, decimals = 2, RoundingMode.HALF_UP) else rounded
        }

        /** One balance, to one decimal, always cut down: it never shows more money than there is. */
        fun balance(rials: Long): ShortMoney = short(rials, unitOf(rials), decimals = 1, RoundingMode.FLOOR)

        /**
         * A balance before and after, like [balance], with more decimals when a small amount would
         * otherwise leave the two looking the same.
         */
        fun balances(before: Long, after: Long): Pair<ShortMoney, ShortMoney> {
            for (decimals in 1..MAX_DECIMALS) {
                val pair = short(before, unitOf(before), decimals, RoundingMode.FLOOR) to short(after, unitOf(after), decimals, RoundingMode.FLOOR)
                if (pair.first != pair.second || before == after) return pair
            }
            return ShortMoney(exact(before), Unit.One) to ShortMoney(exact(after), Unit.One)
        }

        /** The whole amount in tomans: "1,240,000". */
        fun exact(rials: Long): String = DecimalFormat("#,##0.#", DecimalFormatSymbols(Locale.US)).format(tomans(rials))

        private fun tomans(rials: Long): BigDecimal = BigDecimal.valueOf(rials, 1)

        private fun unitOf(rials: Long): Unit {
            val size = tomans(rials).abs()
            return Unit.entries.last { it == Unit.One || size >= BigDecimal(it.tomans) }
        }

        private fun short(rials: Long, unit: Unit, decimals: Int, rounding: RoundingMode): ShortMoney {
            val places = if (unit == Unit.One) 0 else decimals
            val n = tomans(rials).divide(BigDecimal(unit.tomans), places, rounding).stripTrailingZeros()
            return ShortMoney(n.toPlainString(), unit)
        }

        private const val MAX_DECIMALS = 3
    }
}
