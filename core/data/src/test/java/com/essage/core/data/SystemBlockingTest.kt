package com.essage.core.data

import android.content.Context
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The local block list of [SystemBlocking] (the system list is not available under Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SystemBlockingTest {

    private lateinit var context: Context
    private lateinit var db: DataDatabase
    private lateinit var blocking: SystemBlocking

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(DataDatabase.NAME)
        db = DataDatabase(context)
        blocking = SystemBlocking(context, db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DataDatabase.NAME)
    }

    @Test
    fun `a local block applies to the same number under the same or no country code`() = runTest {
        assertTrue(blocking.block("+1 555 010 0199"))
        assertTrue(blocking.shouldDrop("+15550100199"))
        assertTrue(blocking.shouldDrop("(555) 010-0199"))
        assertTrue(blocking.shouldDrop("001 555 010 0199"))
    }

    @Test
    fun `the same digits under another country code are not blocked`() = runTest {
        blocking.block("+1 555 010 0199")
        assertFalse(blocking.shouldDrop("+44 555 010 0199"))
        // Unblocking the other country's number leaves the entry alone.
        blocking.unblock("+44 555 010 0199")
        assertTrue(blocking.shouldDrop("+15550100199"))
        blocking.unblock("+1 555 010 0199")
        assertFalse(blocking.shouldDrop("+15550100199"))
    }

    @Test
    fun `persian digits find the entry written with ascii digits`() = runTest {
        blocking.block("+989121234567")
        assertTrue(blocking.shouldDrop("+۹۸۹۱۲۱۲۳۴۵۶۷"))
        assertTrue(blocking.shouldDrop("۰۹۱۲۱۲۳۴۵۶۷"))
    }

    @Test
    fun `sender ids still match by name`() = runTest {
        blocking.block("BANK-ALERT")
        assertTrue(blocking.shouldDrop("bank-alert"))
        assertFalse(blocking.shouldDrop("OTHER"))
    }
}
