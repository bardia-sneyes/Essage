package com.essage.app.otp

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/** The clean-up is one unique hourly job that follows the settings. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CodeCleanupScheduleTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        // Robolectric doesn't run the startup provider that sets WorkManager up on a phone.
        try {
            WorkManager.initialize(context, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        } catch (e: IllegalStateException) {
            // Already set up by an earlier test.
        }
    }

    private fun states(): List<WorkInfo.State> =
        WorkManager.getInstance(context).getWorkInfosForUniqueWork("code-cleanup").get().map { it.state }

    @Test
    fun enablingQueuesOneJobAndCallingAgainKeepsIt() {
        CodeCleanup.schedule(context, enabled = true)
        CodeCleanup.schedule(context, enabled = true)
        val queued = WorkManager.getInstance(context).getWorkInfosForUniqueWork("code-cleanup").get()
        assertEquals(1, queued.size)
        assertFalse(queued.single().state.isFinished)
    }

    @Test
    fun disablingCancelsIt() {
        CodeCleanup.schedule(context, enabled = true)
        CodeCleanup.schedule(context, enabled = false)
        assertEquals(listOf(WorkInfo.State.CANCELLED), states())
    }
}
