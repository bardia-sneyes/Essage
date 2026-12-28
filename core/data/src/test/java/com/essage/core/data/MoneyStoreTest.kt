package com.essage.core.data

import android.content.Context
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyMark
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
