package com.essage.app.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    @Test
    fun everyWordMustBeFound() {
        assertTrue(SettingsSearch.matches("clear clip", "Clear clipboard after copying"))
        assertTrue(SettingsSearch.matches("CLIPBOARD", "Clear clipboard after copying"))
        assertFalse(SettingsSearch.matches("clipboard zebra", "Clear clipboard after copying"))
    }

    @Test
    fun wordsMatchFromTheirStartOnly() {
        assertTrue(SettingsSearch.matches("lock", "App lock"))
        assertFalse(SettingsSearch.matches("lock", "Spam & blocking"))
        assertFalse(SettingsSearch.matches("board", "Clear clipboard after copying"))
    }

    @Test
    fun blankQueryMatchesNothing() {
        assertFalse(SettingsSearch.matches("", "Theme"))
        assertFalse(SettingsSearch.matches("   ", "Theme"))
    }

    @Test
    fun accentsAndHyphensAreForgiven() {
        assertTrue(SettingsSearch.matches("cafe", "Café"))
        assertTrue(SettingsSearch.matches("one time", "One-time codes"))
        assertTrue(SettingsSearch.matches("onetime", "One-time codes"))
    }

    @Test
    fun arabicYehAndKafMatchPersianOnes() {
        // Typed on an Arabic keyboard: ي and ك instead of ی and ک.
        assertTrue(SettingsSearch.matches("كد", "کدهای یک‌بارمصرف"))
        assertTrue(SettingsSearch.matches("يك", "کدهای یک‌بارمصرف"))
    }

    @Test
    fun zeroWidthNonJoinerAndSpacesDoNotMatter() {
        val text = "کدهای یک‌بارمصرف"
        assertTrue(SettingsSearch.matches("یکبار", text))
        assertTrue(SettingsSearch.matches("یک‌بار", text))
        assertTrue(SettingsSearch.matches("یک بار", text))
        assertTrue(SettingsSearch.matches("پیام‌ها", "پیامها"))
    }

    @Test
    fun hamzaOnHehIsIgnored() {
        // اندازهٔ (with the hamza mark) and اندازه (without) are the same word.
        assertTrue(SettingsSearch.matches("اندازه متن", "اندازهٔ متن"))
        assertTrue(SettingsSearch.matches("اندازهٔ", "اندازه متن"))
    }

    @Test
    fun persianAndArabicDigitsAreDigits() {
        assertEquals("15", SettingsSearch.normalize("۱۵"))
        assertEquals("15", SettingsSearch.normalize("١٥"))
    }

    @Test
    fun indexHidesRowsThePhoneDoesNotShow() {
        val keys = { system: SettingsSystem -> SettingsIndex.entries(system).map { it.key }.toSet() }
        val plain = keys(SettingsSystem())
        assertFalse("language" in plain) // before Android 13
        assertFalse("default_sim" in plain) // one SIM
        assertTrue("test_popup" in plain)
        assertFalse("test_popup" in keys(SettingsSystem(canOverlay = false)))
        assertTrue("bank_cards" in plain && "bank_minimum" in plain && "test_bank_card" in plain)
        assertFalse("test_bank_card" in keys(SettingsSystem(canOverlay = false)))
        assertTrue("language" in keys(SettingsSystem(language = AppLanguage.System)))
    }

    @Test
    fun everyPageIsInTheIndexOnce() {
        val pages = SettingsIndex.entries(SettingsSystem()).filter { it.key == "page" }.map { it.page }
        assertEquals(SettingsPage.entries.toList(), pages)
    }

    @Test
    fun pageRoutesRoundTrip() {
        SettingsPage.entries.forEach { assertEquals(it, SettingsPage.fromRoute(it.route)) }
        assertEquals(null, SettingsPage.fromRoute("nope"))
    }

    @Test
    fun creatorLinksAreHisProfiles() {
        assertEquals("https://github.com/bardia-sneyes", AboutLinks.GITHUB)
        assertEquals("https://www.linkedin.com/in/bardia-hamedmohseni/", AboutLinks.LINKEDIN)
    }

    @Test
    fun creatorIsFoundByName() {
        val about = SettingsIndex.entries(SettingsSystem()).filter { it.page == SettingsPage.About }.map { it.key }
        assertTrue("creator" in about && "github" in about && "linkedin" in about)
    }
}
