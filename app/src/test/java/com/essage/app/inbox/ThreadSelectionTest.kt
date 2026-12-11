package com.essage.app.inbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadSelectionTest {
    private val order = listOf(1L, 2L, 3L, 4L, 5L)

    @Test
    fun `begins with the held thread and grows by taps`() {
        val selection = ThreadSelection.startWith(3).toggle(5)
        assertTrue(selection.active)
        assertEquals(setOf(3L, 5L), selection.ids)
        assertEquals(3L, selection.origin)
    }

    @Test
    fun `letting go of the last one ends it`() {
        assertEquals(ThreadSelection.None, ThreadSelection.startWith(3).toggle(3))
    }

    @Test
    fun `all, then none, without ending`() {
        val all = ThreadSelection.startWith(3).toggleAll(order)
        assertEquals(order.toSet(), all.ids)
        val none = all.toggleAll(order)
        assertTrue(none.active)
        assertEquals(0, none.count)
    }

    @Test
    fun `a drag picks every row between, either way`() {
        val start = ThreadSelection.startWith(1)
        assertEquals(setOf(1L, 2L, 3L, 4L), start.dragged(order, from = 2, to = 4, add = true).ids)
        assertEquals(setOf(1L, 2L, 3L, 4L), start.dragged(order, from = 4, to = 2, add = true).ids)
    }

    @Test
    fun `a drag from a picked row lets go`() {
        val all = ThreadSelection.startWith(1).toggleAll(order)
        assertEquals(setOf(1L, 5L), all.dragged(order, from = 2, to = 4, add = false).ids)
    }

    @Test
    fun `threads that left the list are dropped and selecting goes on`() {
        val selection = ThreadSelection.startWith(3).toggle(5)
        assertEquals(setOf(5L), selection.retain(listOf(1, 5)).ids)
        val empty = selection.retain(listOf(1))
        assertTrue(empty.active)
        assertFalse(3L in empty)
    }
}
