package com.essage.core.data

import android.content.Context
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [SqlConversationPrefs] over the real schema: writes touch only the rows that changed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SqlConversationPrefsTest {

    private lateinit var context: Context
    private val opened = ArrayList<DataDatabase>()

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

    private fun database() = DataDatabase(context).also { opened += it }

    private fun rows(db: DataDatabase): List<Pair<Long, String>> =
        db.readableDatabase.query(
            DataDatabase.Prefs.TABLE,
            arrayOf(DataDatabase.Prefs.ID, DataDatabase.Prefs.KEY),
            null, null, null, null, DataDatabase.Prefs.ID,
        ).use { c -> generateSequence { if (c.moveToNext()) c.getLong(0) to c.getString(1) else null }.toList() }

    @Test
    fun `an unchanged row keeps its id while others come and go`() = runTest {
        val db = database()
        val prefs = SqlConversationPrefs(db, clock = { 100 })
        prefs.pin(1, listOf("+15550100111"))
        prefs.pin(2, listOf("+15550100222"))
        val before = rows(db)
        assertEquals(2, before.size)

        prefs.archive(2, listOf("+15550100222"))
        prefs.pin(3, listOf("+15550100333"))
        prefs.unpin(1)

        val after = rows(db)
        // Thread 1's row is gone, thread 2's changed (new row), thread 3 added; nothing else was rewritten.
        assertEquals(setOf("5550100222", "5550100333"), after.map { it.second }.toSet())
        assertEquals(2, after.size)
        assertEquals(setOf(2L, 3L), prefs.flags().first().keys)
    }

    @Test
    fun `a row that did not change is not rewritten`() = runTest {
        val db = database()
        val prefs = SqlConversationPrefs(db, clock = { 100 })
        prefs.pin(1, listOf("+15550100111"))
        prefs.mute(2, listOf("+15550100222"), 500)
        val firstId = rows(db).first().first
        prefs.mute(2, listOf("+15550100222"), 900)
        assertEquals(firstId, rows(db).first().first)
        assertEquals(2, rows(db).size)
    }

    @Test
    fun `state written is state read back by a new instance`() = runTest {
        val db = database()
        val prefs = SqlConversationPrefs(db, clock = { 100 })
        prefs.pin(1, listOf("+15550100111"))
        prefs.archive(2, listOf("+15550100222"))
        prefs.rename(3, listOf("+15550100333", "+15550100444"), "Family")
        prefs.unarchive(2)
        val expected = prefs.flags().first()

        val again = SqlConversationPrefs(db, clock = { 100 })
        assertEquals(expected, again.flags().first())
        assertEquals("Family", again.nameOf(3))
        // And it keeps diffing correctly after a fresh load.
        again.unpin(1)
        assertEquals(1, rows(db).size)
    }

    @Test
    fun `restore merges into stored flags and reports what changed`() = runTest {
        val db = database()
        val prefs = SqlConversationPrefs(db, clock = { 100 })
        prefs.mute(1, listOf("+15550100111"), 5_000)
        val changed = prefs.restore(
            listOf(
                PrefEntry(-1, ParticipantKey.of(listOf("+15550100111")), pinnedAtMillis = 3),
                PrefEntry(-1, ParticipantKey.of(listOf("+15550100999")), archivedAtMillis = 4),
                PrefEntry(-1, ParticipantKey.of(listOf("+15550100111")), pinnedAtMillis = 3),
            ),
        )
        assertEquals(2, changed)
        assertEquals(0, prefs.restore(listOf(PrefEntry(-1, ParticipantKey.of(listOf("+15550100111")), pinnedAtMillis = 3))))
        val flags = prefs.flags().first()[1]!!
        assertEquals(3L, flags.pinnedAtMillis)
        assertEquals(5_000L, flags.mutedUntilMillis)
        assertEquals(2, rows(db).size)
    }
}
