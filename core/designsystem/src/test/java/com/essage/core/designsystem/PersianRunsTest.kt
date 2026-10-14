package com.essage.core.designsystem

import com.essage.core.designsystem.theme.PersianRuns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersianRunsTest {
    private fun runs(text: String) = PersianRuns.find(text).map { text.substring(it.first, it.last + 1) }

    @Test
    fun wordsAndTheSpacesBetweenThemAreOneRun() {
        assertEquals(listOf("امشب تا دیروقت کار دارم"), runs("امشب تا دیروقت کار دارم 😬"))
    }

    @Test
    fun latinAndDigitsSplitRuns() {
        assertEquals(listOf("آره حتما", "ساعت"), runs("آره حتما! Let's meet at 5 ساعت"))
    }

    @Test
    fun zwnjStaysInsideAWord() {
        assertEquals(listOf("می‌بینمت"), runs("می‌بینمت?"))
    }

    @Test
    fun englishHasNone() {
        assertFalse(PersianRuns.has("Can you bring the blue umbrella?"))
        assertTrue(runs("Can you bring the blue umbrella?").isEmpty())
        assertTrue(PersianRuns.has("Hi سلام"))
    }
}
