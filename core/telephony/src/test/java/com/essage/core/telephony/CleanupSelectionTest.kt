package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test

class CleanupSelectionTest {
    private fun build(
        onlyThreads: Collection<Long>? = null,
        keepThreads: Collection<Long> = emptyList(),
        keepIds: Collection<Long> = emptyList(),
    ) = CleanupSelection.build("date", 1000, "locked", "_id", "thread_id", onlyThreads, keepThreads, keepIds, extra = "type != 3")

    @Test
    fun everythingOldButLockedAndDrafts() {
        assertEquals("date < 1000 AND locked = 0 AND (type != 3)", build())
    }

    @Test
    fun limitsAndKeeps() {
        assertEquals(
            "date < 1000 AND locked = 0 AND (type != 3) AND thread_id IN (4,5) AND thread_id NOT IN (9) AND _id NOT IN (1,2)",
            build(onlyThreads = listOf(4L, 5L), keepThreads = listOf(9L), keepIds = listOf(1L, 2L)),
        )
    }
}
