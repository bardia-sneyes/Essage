package com.essage.core.intelligence

import com.essage.core.intelligence.ShortMoney.Unit.Billion
import com.essage.core.intelligence.ShortMoney.Unit.Million
import com.essage.core.intelligence.ShortMoney.Unit.One
import com.essage.core.intelligence.ShortMoney.Unit.Thousand
import org.junit.Assert.assertEquals
import org.junit.Test

/** Amounts are given in rials and read in tomans, a tenth of them. */
class ShortMoneyTest {
    @Test
    fun amounts() {
        assertEquals(ShortMoney("20", Million), ShortMoney.amount(200_000_000))
        assertEquals(ShortMoney("1.24", Million), ShortMoney.amount(12_400_000))
        assertEquals(ShortMoney("45", Thousand), ShortMoney.amount(450_000))
        assertEquals(ShortMoney("42.77", Thousand), ShortMoney.amount(427_700))
        assertEquals(ShortMoney("1.5", Billion), ShortMoney.amount(15_000_000_000))
        assertEquals(ShortMoney("818", One), ShortMoney.amount(8_184))
        assertEquals(ShortMoney("0", One), ShortMoney.amount(0))
    }

    @Test
    fun anAmountThatRoundsUpTakesTheNextUnit() {
        assertEquals(ShortMoney("1", Million), ShortMoney.amount(9_999_990))
        assertEquals(ShortMoney("1", Billion), ShortMoney.amount(9_999_999_990))
    }

    @Test
    fun balancesAreCutNotRounded() {
        assertEquals(ShortMoney("19.7", Million), ShortMoney.balance(197_600_000))
        assertEquals(ShortMoney("12.4", Million) to ShortMoney("19.7", Million), ShortMoney.balances(124_000_000, 197_600_000))
        assertEquals("overdrawn never looks better than it is", ShortMoney("-1.3", Million), ShortMoney.balance(-12_100_000))
    }

    @Test
    fun aSmallAmountGetsTheDecimalsThatShowIt() {
        assertEquals(ShortMoney("52.98", Million) to ShortMoney("52.93", Million), ShortMoney.balances(529_800_000, 529_350_000))
        assertEquals(ShortMoney("152.94", Million) to ShortMoney("152.93", Million), ShortMoney.balances(1_529_400_000, 1_529_399_000))
        // Too close for any short form: the whole numbers.
        assertEquals(ShortMoney("152,940,900", One) to ShortMoney("152,940,800", One), ShortMoney.balances(1_529_409_000, 1_529_408_000))
    }

    @Test
    fun theWholeAmount() {
        assertEquals("1,240,000", ShortMoney.exact(12_400_000))
        assertEquals("818.4", ShortMoney.exact(8_184))
        assertEquals("-5,000", ShortMoney.exact(-50_000))
    }
}
