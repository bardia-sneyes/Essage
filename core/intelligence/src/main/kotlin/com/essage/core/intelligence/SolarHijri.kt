package com.essage.core.intelligence

import java.time.DateTimeException
import java.time.LocalDate

/** Dates of the Persian (Jalali) calendar, which Iranian texts use. Right for the years 1178 to 1633. */
internal object SolarHijri {
    /** Month names as [TextNormalizer.normalize] leaves them, Farvardin first. */
    val MONTHS = listOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "ابان", "اذر", "دی", "بهمن", "اسفند")

    data class Day(val year: Int, val month: Int, val day: Int)

    fun of(date: LocalDate): Day {
        var year = date.year - 621
        if (firstDay(year).isAfter(date)) year--
        val n = (date.toEpochDay() - firstDay(year).toEpochDay()).toInt()
        return if (n < LONG_MONTHS) Day(year, n / 31 + 1, n % 31 + 1) else Day(year, (n - LONG_MONTHS) / 30 + 7, (n - LONG_MONTHS) % 30 + 1)
    }

    /** Null for a day that doesn't exist, like 31 Mehr. */
    fun toDate(year: Int, month: Int, day: Int): LocalDate? {
        if (year !in 1178..1633 || month !in 1..12 || day !in 1..length(year, month)) return null
        val before = if (month <= 6) (month - 1) * 31 else LONG_MONTHS + (month - 7) * 30
        return firstDay(year).plusDays((before + day - 1).toLong())
    }

    /** The last day of a month. */
    fun endOf(year: Int, month: Int): LocalDate? = toDate(year, month, length(year, month))

    private fun length(year: Int, month: Int): Int = when {
        month <= 6 -> 31
        month < 12 -> 30
        isLeap(year) -> 30
        else -> 29
    }

    /** Eight leap years in a 33-year cycle. */
    private fun isLeap(year: Int): Boolean = Math.floorMod(25 * year + 11, 33) < 8

    /** 1 Farvardin. Counted from 1 Farvardin 1400, 21 March 2021. */
    private fun firstDay(year: Int): LocalDate {
        if (year !in 1..3000) throw DateTimeException("Year $year")
        val leaps = if (year >= BASE_YEAR) (BASE_YEAR until year).count(::isLeap) else -(year until BASE_YEAR).count(::isLeap)
        return BASE.plusDays((year - BASE_YEAR) * 365L + leaps)
    }

    private const val BASE_YEAR = 1400
    private val BASE: LocalDate = LocalDate.of(2021, 3, 21)
    private const val LONG_MONTHS = 6 * 31
}
