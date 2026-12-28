package com.essage.core.data

import android.content.Context
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [SqlMoney] over the real schema. Accounts and amounts are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MoneyStoreTest {
    private lateinit var context: Context
    private val opened = ArrayList<DataDatabase>()
    private var now = 10L

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
    }

    @After
    fun tearDown() {
        opened.forEach { it.close() }
        context.deleteDatabase(DataDatabase.NAME)
    }

    private fun store() = SqlMoney(DataDatabase(context).also { opened += it }, clock = { now })

    @Test
    fun `labels, shops and notes share a movement and are read back`() = runTest {
        val store = store()
        store.remember("k", "Barg", null)
        store.label(listOf("k", "l"), "shopping")
        store.note("k", " a gift ")
        now = 20
        store.remember("k", null, "1214")
        assertEquals(MoneyMark("k", "shopping", "Barg", "1214", "a gift", 10), store().current().marks["k"])
        assertEquals("shopping", store.current().marks["l"]?.category)
    }

    @Test
    fun `a movement nothing is known about takes no room`() = runTest {
        val store = store()
        store.label(listOf("k"), "shopping")
        store.label(listOf("k"), null)
        store.note("n", "  ")
        store.remember("r", null, null)
        assertTrue(store.current().marks.isEmpty())
    }

    @Test
    fun `own categories are made once, and removing one takes its labels along`() = runTest {
        val store = store()
        val gym = store.addCategory(" Gym ", incoming = false)!!
        assertEquals(gym, store.addCategory("gym", incoming = false))
        assertEquals(MoneyCategory.Side.In, store.addCategory("Gym", incoming = true)?.side)
        assertNull(store.addCategory(" ", incoming = false))
        store.label(listOf("k"), gym.id)
        store.remember("k", "Shop", null)
        store.removeCategory(gym.id)
        assertEquals(1, store.current().custom.size)
        assertEquals(MoneyMark("k", null, "Shop", updatedAtMillis = 10), store.current().marks["k"])
    }

    @Test
    fun `an account keeps what else was said about it`() = runTest {
        val store = store()
        store.setBusiness("Saman|1", true)
        store.nameAccount("Saman|1", " Shop ")
        store.leaveOut("Saman|1", true)
        val data = store().current()
        assertEquals(true, data.business["Saman|1"])
        assertEquals("Shop", data.accountNames["Saman|1"])
        assertEquals(setOf("Saman|1"), data.leftOut)
        store.nameAccount("Saman|1", "")
        assertEquals(emptyMap<String, String>(), store.current().accountNames)
    }

    @Test
    fun `a split is kept until the movement is labelled whole`() = runTest {
        val store = store()
        val parts = listOf(MoneyPart("home", 3), MoneyPart("fun", 7))
        store.split("k", parts)
        assertEquals(MoneyMark("k", "fun", updatedAtMillis = 10, parts = parts), store().current().marks["k"])
        store.label(listOf("k"), "home")
        assertEquals(emptyList<MoneyPart>(), store.current().marks["k"]?.parts)
    }

    @Test
    fun `merging moves labels, splits and rules`() = runTest {
        val store = store()
        val gym = store.addCategory("Gym", incoming = false)!!
        store.label(listOf("a"), gym.id)
        store.split("b", listOf(MoneyPart(gym.id, 4), MoneyPart("fun", 6)))
        store.putRules(listOf(MoneyRule(MoneyRule.Kind.Contact, "c", gym.id)))
        store.mergeCategory(gym.id, "fun")
        val data = store().current()
        assertEquals("fun", data.marks["a"]?.category)
        assertEquals("fun" to emptyList<MoneyPart>(), data.marks["b"]?.let { it.category to it.parts })
        assertEquals("fun", data.rule(MoneyRule.Kind.Contact, "c")?.category)
        assertTrue(data.custom.isEmpty())
        store.mergeCategory("fun", "salary")
        assertEquals("not between money in and out", "fun", store.current().marks["a"]?.category)
        store.mergeCategory("fun", "home")
        assertTrue(store.current().categories.first { it.id == "fun" }.hidden)
    }

    @Test
    fun `clearing labels leaves notes, names and rules`() = runTest {
        val store = store()
        store.label(listOf("a", "b"), "fun")
        store.note("a", "gift")
        store.setLooks(listOf(MoneyLook("fun", limitRials = 90)))
        store.putRules(listOf(MoneyRule(MoneyRule.Kind.Amount, "x", "fun")))
        store.clearLabels()
        val data = store().current()
        assertEquals(setOf("a"), data.marks.keys)
        assertNull(data.marks["a"]?.category)
        assertEquals(90L, data.looks["fun"]?.limitRials)
        store.removeRule(MoneyRule.Kind.Amount, "x")
        assertTrue(store.current().rules.isEmpty())
    }

    @Test
    fun `restoring adds what is missing and changes nothing here`() = runTest {
        val store = store()
        store.label(listOf("k"), "home")
        store.setBusiness("Saman|1", true)
        val backup = MoneyData(
            marks = mapOf("k" to MoneyMark("k", "fun"), "new" to MoneyMark("new", "c-1", updatedAtMillis = 3)),
            business = mapOf("Saman|1" to false, "Blu|" to true),
            custom = listOf(MoneyCategory("c-1", MoneyCategory.Side.Out, name = "Gym")),
        )
        assertEquals(3, store.restore(backup))
        val data = store().current()
        assertEquals("home", data.marks["k"]?.category)
        assertEquals(backup.marks["new"], data.marks["new"])
        assertEquals(mapOf("Saman|1" to true, "Blu|" to true), data.business)
        assertEquals(backup.custom, data.custom)
        assertEquals(0, store.restore(backup))
    }
}
