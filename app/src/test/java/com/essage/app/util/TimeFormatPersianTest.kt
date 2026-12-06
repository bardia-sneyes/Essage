package com.essage.app.util

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** The Persian UI: Jalali dates and the day words from the string resources (needs ICU and resources). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class TimeFormatPersianTest {
    private val zone = ZoneOffset.UTC
    private val persian = Locale.forLanguageTag("fa-IR")

    // Sunday 11 Oct 2026, 15:30 UTC = 19 Mehr 1405
    private val now = at(2026, 10, 11, 15, 30)

    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).toInstant(zone).toEpochMilli()

    @Before
    fun installResources() {
        AppText.install(ApplicationProvider.getApplicationContext())
    }

    @Test
    fun relativeDaysFollowTheLanguage() {
        assertEquals("امروز", TimeFormat.dayLabel(at(2026, 10, 11, 0, 1), now, zone, persian))
        assertEquals("دیروز", TimeFormat.dayLabel(at(2026, 10, 10, 12, 0), now, zone, persian))
        assertEquals("فردا 09:00", TimeFormat.scheduleLabel(at(2026, 10, 12, 9, 0), now, zone, persian, is24Hour = true))
        assertEquals("Tomorrow 09:00", TimeFormat.scheduleLabel(at(2026, 10, 12, 9, 0), now, zone, Locale.US, is24Hour = true))
    }

    @Test
    fun inboxDatesAreJalali() {
        assertEquals("09:05", TimeFormat.conversationTime(at(2026, 10, 11, 9, 5), now, zone, persian))
        // 4 Oct 2026 = 12 Mehr 1405
        assertEquals("12 مهر", TimeFormat.conversationTime(at(2026, 10, 4, 8, 0), now, zone, persian))
    }

    @Test
    fun theYearIsTheJalaliYear() {
        // 1 Jan 2026 is 11 Dey 1404: the same Gregorian year as now, the previous Jalali one.
        assertEquals("11 دی 1404", TimeFormat.conversationTime(at(2026, 1, 1, 0, 0), now, zone, persian))
        assertEquals("10 دی 1404", TimeFormat.dayLabel(at(2025, 12, 31, 12, 0), now, zone, persian))
        // 22 Mar 2026 is 1 Farvardin 1405: this Jalali year.
        assertEquals(true, TimeFormat.dayLabel(at(2026, 3, 22, 12, 0), now, zone, persian).endsWith("فروردین"))
    }

    @Test
    fun zoneOffsetMovesTheJalaliDay() {
        val tehran = java.time.ZoneId.of("Asia/Tehran")
        // 20:30 UTC on 3 Oct is already 4 Oct (12 Mehr) in Tehran (+03:30).
        assertEquals("11 مهر", TimeFormat.conversationTime(at(2026, 10, 3, 20, 30), now, zone, persian))
        assertEquals("12 مهر", TimeFormat.conversationTime(at(2026, 10, 3, 20, 30), now, tehran, persian))
    }

    @Test
    fun twelveHourSettingInPersian() {
        val label = TimeFormat.scheduleLabel(at(2026, 10, 12, 17, 30), now, zone, persian, is24Hour = false)
        assertEquals(true, label.startsWith("فردا 5:30"))
    }
}
