package com.essage.core.data

import android.content.Context
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [SqlDrafts] writes only the rows that changed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DraftRowChangesTest {

    private fun draft(thread: Long, text: String, at: Long = 1L) =
        Draft(thread, ParticipantKey.of(listOf("555000$thread")), listOf("555000$thread"), text, at)

    @Test
    fun `unchanged lists change nothing`() {
        val list = listOf(draft(1, "a"), draft(2, "b"))
        val changes = DraftRowChanges.between(list, list.reversed())
        assertTrue(changes.delete.isEmpty())
        assertTrue(changes.insert.isEmpty())
    }

    @Test
    fun `an edited draft replaces only its own row`() {
        val before = listOf(draft(1, "a"), draft(2, "b"))
        val after = listOf(draft(1, "a more", 5L), draft(2, "b"))
        val changes = DraftRowChanges.between(before, after)
        assertEquals(listOf(draft(1, "a")), changes.delete)
        assertEquals(listOf(draft(1, "a more", 5L)), changes.insert)
    }

    @Test
    fun `added and removed drafts`() {
        val kept = draft(1, "a")
        val changes = DraftRowChanges.between(listOf(kept, draft(2, "b")), listOf(draft(3, "c"), kept))
        assertEquals(listOf(draft(2, "b")), changes.delete)
        assertEquals(listOf(draft(3, "c")), changes.insert)
    }

    @Test
    fun `duplicate rows are collapsed to what the list says`() {
        val d = draft(1, "a")
        val changes = DraftRowChanges.between(listOf(d, d), listOf(d))
        assertEquals(listOf(d), changes.delete)
        assertEquals(listOf(d), changes.insert)
    }

    @Test
    fun `saving one draft leaves the other rows alone`() = runTest {
        val context: Context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
        val database = DataDatabase(context)
        try {
            var now = 10L
            val drafts = SqlDrafts(database) { now }
            drafts.save(1, listOf("+15550100001"), "one")
            drafts.save(2, listOf("+15550100002"), "two")
            fun ids(): Map<String, Long> = database.readableDatabase
                .query("message_drafts", arrayOf("_id", "body"), null, null, null, null, null)
                .use { c -> buildMap { while (c.moveToNext()) put(c.getString(1), c.getLong(0)) } }
            val before = ids()

            now = 20L
            drafts.save(2, listOf("+15550100002"), "two, edited")

            val after = ids()
            assertEquals(before["one"], after["one"])
            assertEquals(setOf("one", "two, edited"), after.keys)
            assertEquals(listOf("two, edited", "one"), SqlDrafts(database).current().map { it.text })

            drafts.save(2, listOf("+15550100002"), " ")
            assertEquals(setOf("one"), ids().keys)
        } finally {
            database.close()
            context.deleteDatabase(DataDatabase.NAME)
        }
    }
}
