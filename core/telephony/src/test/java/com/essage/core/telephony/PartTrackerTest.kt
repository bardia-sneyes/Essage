package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test

class PartTrackerTest {

    @Test
    fun singlePartResolvesImmediately() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Sent, tracker.report(1, 1, success = true))
        assertEquals(SendOutcome.Failed, tracker.report(2, 1, success = false))
    }

    @Test
    fun multipartIsSentWhenAllPartsSucceed() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, success = true))
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, success = true))
        assertEquals(SendOutcome.Sent, tracker.report(1, 3, success = true))
    }

    @Test
    fun anyFailedPartFailsTheMessage() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, success = true))
        assertEquals(SendOutcome.Failed, tracker.report(1, 3, success = false))
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, success = true))
    }

    @Test
    fun messagesAreTrackedIndependently() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 2, success = true))
        assertEquals(SendOutcome.Pending, tracker.report(2, 2, success = true))
        assertEquals(SendOutcome.Sent, tracker.report(2, 2, success = true))
        assertEquals(SendOutcome.Sent, tracker.report(1, 2, success = true))
    }

    @Test
    fun progressSurvivesANewTrackerOnTheSameStore() {
        val store = InMemoryPartProgressStore()
        assertEquals(SendOutcome.Pending, PartTracker(store).report(1, 3, success = true))
        assertEquals(SendOutcome.Pending, PartTracker(store).report(1, 3, success = true))
        assertEquals(SendOutcome.Sent, PartTracker(store).report(1, 3, success = true))
    }

    @Test
    fun failureSurvivesANewTrackerOnTheSameStore() {
        val store = InMemoryPartProgressStore()
        assertEquals(SendOutcome.Failed, PartTracker(store).report(1, 2, success = false))
        assertEquals(SendOutcome.Pending, PartTracker(store).report(1, 2, success = true))
    }
}
