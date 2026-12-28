package com.essage.app.settings

import android.app.Application
import android.content.Context
import org.robolectric.RuntimeEnvironment
import com.essage.core.designsystem.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SettingsStoreTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    @Test
    fun defaults() {
        val settings = SettingsStore(context).current
        assertEquals(ThemeMode.System, settings.themeMode)
        assertEquals(TextSize.Default, settings.textSize)
    }

    @Test
    fun bankCardsStartOnAndStayAsChosen() {
        val store = SettingsStore(context)
        assertTrue(store.current.bankCards)
        assertEquals(BankMinimum.Every, store.current.bankMinimum)
        store.update { it.copy(bankCards = false, bankMinimum = BankMinimum.OneMillion) }
        val reread = SettingsStore(context).current
        assertFalse(reread.bankCards)
        assertEquals(BankMinimum.OneMillion, reread.bankMinimum)
        assertEquals(10_000_000L, reread.bankMinimum.rials)
    }

    @Test
    fun moneyStartsOnAndStaysAsChosen() {
        val store = SettingsStore(context)
        assertTrue(store.current.money)
        assertEquals(BankMinimum.FiveHundredThousand, store.current.moneyMinimum)
        assertEquals(1, store.current.moneyMonthStart)
        store.update {
            it.copy(
                money = false,
                moneyMinimum = BankMinimum.OneMillion,
                moneyDepositMinimum = BankMinimum.Every,
                moneyAskOnCard = false,
                moneyAskAtUnlock = false,
                moneyMonthStart = 25,
                moneyCountPeople = true,
                moneyAutoSales = false,
            )
        }
        val reread = SettingsStore(context).current
        assertFalse(reread.money)
        assertEquals(store.current, reread)
        assertEquals(25, reread.moneyOptions.monthStart)
        assertTrue(reread.moneyOptions.countPeople)
        assertEquals(BankMinimum.OneMillion, reread.moneyMinimum)
        assertEquals("the cards' own minimum is another setting", BankMinimum.Every, reread.bankMinimum)
    }

    /** An update must not start showing balances to someone who turned popups or message text off. */
    @Test
    fun bankCardsStartOffWherePopupsOrTextWereOff() {
        prefs.edit().putBoolean("otp_overlay", false).commit()
        assertFalse(SettingsStore(context).current.bankCards)
        prefs.edit().putBoolean("otp_overlay", true).putString("notification_preview", "Hide").commit()
        assertFalse(SettingsStore(context).current.bankCards)
        prefs.edit().putBoolean("bank_cards", true).commit()
        assertTrue("their own choice wins", SettingsStore(context).current.bankCards)
    }

    @Test
    fun themeAndTextSizeSurviveANewStore() {
        SettingsStore(context).update { it.copy(themeMode = ThemeMode.Dark, textSize = TextSize.Large) }
        val reread = SettingsStore(context).current
        assertEquals(ThemeMode.Dark, reread.themeMode)
        assertEquals(TextSize.Large, reread.textSize)
    }

    @Test
    fun anUnknownSavedSizeFallsBackToDefault() {
        prefs.edit().putString("text_size", "Gigantic").commit()
        assertEquals(TextSize.Default, SettingsStore(context).current.textSize)
    }

    @Test
    fun theOldWallpaperAccentKeyIsIgnoredAndDropped() {
        prefs.edit().putBoolean("dynamic_color", true).commit()
        val store = SettingsStore(context)
        assertEquals(TextSize.Default, store.current.textSize)
        store.update { it.copy(textSize = TextSize.Large) }
        assertFalse(prefs.contains("dynamic_color"))
    }

    @Test
    fun stepsScaleAsSpecified() {
        assertEquals(listOf(0.9f, 1.0f, 1.15f), TextSize.entries.map { it.scale })
        assertTrue(TextSize.entries.zipWithNext().all { (a, b) -> a.scale < b.scale })
    }

    @Test
    fun stepsAreFoundByName() {
        TextSize.entries.forEach { assertEquals(it, TextSize.fromName(it.name)) }
        assertEquals(TextSize.Default, TextSize.fromName(null))
    }

    @Test
    fun retiredStepsBecomeLarge() {
        assertEquals(TextSize.Large, TextSize.fromName("Larger"))
        assertEquals(TextSize.Large, TextSize.fromName("Largest"))
    }

    @Test
    fun theVersionIsRecordedAndNoStoredValueChanges() {
        prefs.edit().putString("text_size", "Large").putBoolean("app_lock", true).commit()
        val before = prefs.all.toMap()
        SettingsStore(context)
        assertEquals(SettingsStore.VERSION, prefs.getInt(SettingsStore.KEY_VERSION, 0))
        assertEquals(before, prefs.all.toMap() - SettingsStore.KEY_VERSION)
    }

    @Test
    fun aNewerVersionIsLeftAlone() {
        prefs.edit().putInt(SettingsStore.KEY_VERSION, SettingsStore.VERSION + 5).commit()
        SettingsStore(context)
        assertEquals(SettingsStore.VERSION + 5, prefs.getInt(SettingsStore.KEY_VERSION, 0))
    }

    @Test
    fun updatesFromManyThreadsLeaveTheFileMatchingTheState() {
        val store = SettingsStore(context)
        val sizes = TextSize.entries
        val threads = List(8) { t ->
            Thread { repeat(50) { i -> store.update { it.copy(textSize = sizes[(t + i) % sizes.size], appLock = (t + i) % 2 == 0) } } }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        val last = store.current
        val reread = SettingsStore(context).current
        assertEquals(last.textSize, reread.textSize)
        assertEquals(last.appLock, reread.appLock)
    }
}
