package com.essage.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UndoNoticesTest {
    private val log = mutableListOf<String>()
    private val notices = UndoNotices()

    private fun notice(name: String) = UndoNotice(name, expired = { log += "$name expired" }) { log += "$name undone" }

    @Test
    fun `a notice ends once`() {
        val first = notice("first")
        notices.offer(first)
        notices.settle(first, undone = true)
        notices.settle(first, undone = false)
        notices.close()
        assertEquals(listOf("first undone"), log)
        assertNull(notices.current.value)
    }

    @Test
    fun `a new notice expires the one before, whose snackbar then says nothing more`() {
        val first = notice("first")
        val second = notice("second")
        notices.offer(first)
        notices.offer(second)
        notices.settle(first, undone = false)
        assertEquals(listOf("first expired"), log)
        assertEquals(second, notices.current.value)
    }

    @Test
    fun `leaving the screen expires what is left`() {
        notices.offer(notice("first"))
        notices.close()
        assertEquals(listOf("first expired"), log)
    }
}
