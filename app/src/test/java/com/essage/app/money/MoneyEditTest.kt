package com.essage.app.money

import android.app.Application
import androidx.compose.ui.text.AnnotatedString
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
import com.essage.app.settings.moved
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the label editor keeps, the amount field, the order of categories and the table for Excel. Made-up data. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class MoneyEditTest {
    private val zone = ZoneId.of("Asia/Tehran")
    private val store = FakeMoneyStore()

    private fun state(): MoneyState {
        val moves = listOf(12_400_000L, 12_400_000L, 3_000_005L)
        val records = moves.mapIndexed { i, rials ->
            MoneyBooks.Record(i + 1L, 1, "x", NOW + i * 86_400_000L, BankMovement(Bank.Saman, "111-1", i == 2, rials, 90_000_000L + i, BankMovement.Kind.Other))
        }
        return MoneyState(MoneyBooks.build(records, store.data.value, zone), store.data.value)
    }

    private fun entry() = state().book.entries.single { it.messageId == 2L }

    private fun save(change: (MoneyEdit) -> MoneyEdit) = runBlocking {
        val before = MoneyEdit.of(entry(), store.data.value)
        change(before).save(store, entry(), before)
    }

    @Test
    fun nothingChangedWritesNothing() {
        save { it }
        assertTrue(store.data.value.marks.isEmpty())
        assertTrue(store.data.value.rules.isEmpty())
    }

    @Test
    fun aLabelANoteANameAndASide() {
        save { it.picked("home", mayClear = false).copy(note = " rent ", name = "Landlord", business = true) }
        val entry = entry()
        assertEquals("home", entry.category?.id)
        assertEquals("rent", entry.note)
        assertEquals("Landlord", entry.payee)
        assertEquals(true, entry.business)
        save { it.picked("home", mayClear = true) }
        assertNull(entry().category)
    }

    @Test
    fun aSplitAddsUpAndComesBackAsItWas() {
        var edit = MoneyEdit(category = "groceries").startSplit()
        assertFalse(edit.canSave(12_400_000))
        edit = edit.picked("health", mayClear = true)
        assertFalse("an empty share", edit.canSave(12_400_000))
        fun typed(tomans: String) = edit.copy(split = edit.split.map { if (it.category == "health") it.copy(tomans = tomans) else it })
        assertFalse("more than was paid", typed("1240000").canSave(12_400_000))
        assertTrue(typed("400000").canSave(12_400_000))
        save { typed("400000") }
        val parts = listOf(MoneyPart("groceries", 8_400_000), MoneyPart("health", 4_000_000))
        assertEquals(parts, store.data.value.marks.values.single().parts)
        val again = MoneyEdit.of(entry(), store.data.value)
        assertEquals(parts, again.parts(12_400_000))
        save { it.endSplit() }
        assertEquals("groceries", entry().category?.id)
        assertTrue(entry().parts.isEmpty())
    }

    @Test
    fun alwaysForThisAmountLabelsTheOthers() {
        save { it.picked("home", mayClear = false).copy(always = true) }
        assertEquals(listOf("home", "home"), state().book.entries.filter { !it.incoming }.map { it.category?.id })
        save { it.copy(always = false) }
        assertTrue(store.data.value.rules.isEmpty())
    }

    @Test
    fun anAmountIsGroupedWhileTyped() {
        val field = TomansField(RuntimeEnvironment.getApplication())
        val shown = field.filter(AnnotatedString("1240000"))
        assertEquals("1,240,000", shown.text.text)
        val map = shown.offsetMapping
        (0..7).forEach { assertEquals(it, map.transformedToOriginal(map.originalToTransformed(it))) }
        assertEquals(9, map.originalToTransformed(7))
        assertEquals("1240000", TomansField.clean("۰۱٬۲۴۰٬۰۰۰ تومان"))
        assertEquals(12_400_000L, TomansField.rials("1240000"))
        assertEquals(0L, TomansField.rials(""))
    }

    @Test
    fun aCategoryMovesAmongThoseOfItsSide() {
        val data = store.data.value
        fun order(side: MoneyCategory.Side) = store.data.value.categories.filter { it.side == side }.map { it.id }
        runBlocking { store.setLooks(data.moved("eating_out", -1)) }
        assertEquals(listOf("eating_out", "groceries", "shopping"), order(MoneyCategory.Side.Out).take(3))
        assertTrue("nowhere to go", store.data.value.moved("eating_out", -1).isEmpty())
        runBlocking { store.setLooks(store.data.value.moved("salary", 1)) }
        assertEquals(listOf(MoneyCategory.SALES, "salary"), order(MoneyCategory.Side.In).take(2))
    }

    @Test
    fun theTableForExcel() {
        save { it.copy(note = "=HYPERLINK(\"x\")", split = listOf(MoneyEdit.Share("groceries"), MoneyEdit.Share("health", "400000"))) }
        val csv = MoneyExport.csv(RuntimeEnvironment.getApplication(), state(), zone)
        assertEquals('\uFEFF', csv.first())
        val lines = csv.trimEnd().split("\r\n")
        assertEquals("the header, a deposit, a split in two and a payment", 5, lines.size)
        assertTrue(lines[0], lines[0].drop(1).startsWith("Persian date,Date,Time,Bank"))
        assertTrue("rials that don't make a whole Toman stay", "In,300000.5," in lines[1])
        assertTrue(lines[2], ",Out,840000,Groceries," in lines[2])
        assertTrue("a formula is only words", "\"'=HYPERLINK(\"\"x\"\")\"" in lines[2])
        assertTrue(lines[3], ",Out,400000,Health," in lines[3])
        assertTrue(lines[4], ",Out,1240000,," in lines[4])
        assertTrue(lines[4], Regex("^\\d{4}/\\d{2}/\\d{2},\\d{4}-\\d{2}-\\d{2},\\d{2}:\\d{2},").containsMatchIn(lines[4]))
        assertTrue(store.data.value.rules.none { it.kind == MoneyRule.Kind.Amount })
    }

    private companion object {
        const val NOW = 1_796_000_000_000L
    }
}
