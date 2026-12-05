package com.essage.core.designsystem.component

import org.junit.Assert.assertEquals
import org.junit.Test

class InitialsTest {
    @Test
    fun twoWords_takesBothInitials() = assertEquals("BS", initialsOf("bardia sneyes"))

    @Test
    fun oneWord_takesOneInitial() = assertEquals("M", initialsOf("Mom"))

    @Test
    fun extraWhitespace_isIgnored() = assertEquals("AB", initialsOf("  Ada   Byron  Lovelace "))

    @Test
    fun phoneNumber_showsHash() = assertEquals("#", initialsOf("+1 555 0100"))

    @Test
    fun blank_showsHash() = assertEquals("#", initialsOf("   "))

    @Test
    fun nonLatinScript_works() = assertEquals("ب", initialsOf("بردیا"))

    @Test
    fun twoPersianInitials_areKeptApartByZwnj() = assertEquals("ب\u200Cس", initialsOf("بردیا سنایی"))

    @Test
    fun mixedScripts_getNoSeparator() = assertEquals("بS", initialsOf("بردیا Sneyes"))
}
