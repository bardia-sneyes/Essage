package com.essage.app.notifications

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingMmsDownloadsTest {
    @Test
    fun aFailureIsReportedOnlyForADownloadTheUserStarted() {
        assertFalse(PendingMmsDownloads.failed(901))
        PendingMmsDownloads.request(901, threadId = 5, tag = "mms_pending:5", id = 901)
        assertTrue(PendingMmsDownloads.failed(901))
        assertFalse("told once", PendingMmsDownloads.failed(901))
    }

    @Test
    fun aPictureLandingEndsTheRequestsOfItsThread() {
        PendingMmsDownloads.request(910, threadId = 6, tag = "mms_pending:6", id = 910)
        PendingMmsDownloads.request(911, threadId = 7, tag = "mms_pending:7", id = 911)
        assertEquals(listOf(910), PendingMmsDownloads.landed(6).map { it.id })
        assertTrue(PendingMmsDownloads.landed(6).isEmpty())
        assertEquals(listOf(911), PendingMmsDownloads.landed(7).map { it.id })
    }
}
