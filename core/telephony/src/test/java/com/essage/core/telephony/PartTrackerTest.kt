package com.essage.core.telephony

import org.junit.Assert.assertEquals
import org.junit.Test

class PartTrackerTest {

    @Test
    fun singlePartResolvesImmediately() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Sent, tracker.report(1, 1, PartResult.Ok))
        assertEquals(SendOutcome.Failed, tracker.report(2, 1, PartResult.Failed))
    }

    @Test
    fun multipartIsSentWhenAllPartsSucceed() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, PartResult.Ok))
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, PartResult.Ok))
        assertEquals(SendOutcome.Sent, tracker.report(1, 3, PartResult.Ok))
    }

    @Test
    fun anyFailedPartFailsTheMessage() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, PartResult.Ok))
        assertEquals(SendOutcome.Failed, tracker.report(1, 3, PartResult.Failed))
        assertEquals(SendOutcome.Pending, tracker.report(1, 3, PartResult.Ok))
    }

    @Test
    fun messagesAreTrackedIndependently() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 2, PartResult.Ok))
        assertEquals(SendOutcome.Pending, tracker.report(2, 2, PartResult.Ok))
        assertEquals(SendOutcome.Sent, tracker.report(2, 2, PartResult.Ok))
        assertEquals(SendOutcome.Sent, tracker.report(1, 2, PartResult.Ok))
    }

    @Test
    fun progressSurvivesANewTrackerOnTheSameStore() {
        val store = InMemoryPartProgressStore()
        assertEquals(SendOutcome.Pending, PartTracker(store).report(1, 3, PartResult.Ok))
        assertEquals(SendOutcome.Pending, PartTracker(store).report(1, 3, PartResult.Ok))
        assertEquals(SendOutcome.Sent, PartTracker(store).report(1, 3, PartResult.Ok))
    }

    @Test
    fun failureSurvivesANewTrackerOnTheSameStore() {
        val store = InMemoryPartProgressStore()
        assertEquals(SendOutcome.Failed, PartTracker(store).report(1, 2, PartResult.Failed))
        assertEquals(SendOutcome.Pending, PartTracker(store).report(1, 2, PartResult.Ok))
    }

    @Test
    fun noServiceOnEveryPartLetsTheMessageWait() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.NoService, tracker.report(1, 1, PartResult.NoService))
        assertEquals(SendOutcome.Pending, tracker.report(2, 3, PartResult.NoService))
        assertEquals(SendOutcome.Pending, tracker.report(2, 3, PartResult.NoService))
        assertEquals(SendOutcome.NoService, tracker.report(2, 3, PartResult.NoService))
    }

    @Test
    fun noServiceAfterAPartWentOutFailsInsteadOfRepeatingIt() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 2, PartResult.Ok))
        assertEquals(SendOutcome.Failed, tracker.report(1, 2, PartResult.NoService))
    }

    @Test
    fun aHardFailureWinsOverNoService() {
        val tracker = PartTracker()
        assertEquals(SendOutcome.Pending, tracker.report(1, 2, PartResult.NoService))
        assertEquals(SendOutcome.Failed, tracker.report(1, 2, PartResult.Failed))
    }

    @Test
    fun forgottenAndUnkeptProgressIsDropped() {
        val store = InMemoryPartProgressStore()
        val tracker = PartTracker(store)
        tracker.report(1, 3, PartResult.Ok)
        tracker.report(2, 3, PartResult.Ok)
        tracker.report(3, 3, PartResult.Ok)
        tracker.forget(1)
        tracker.retainOnly(setOf(3L))
        assertEquals(setOf(3L), store.ids())
    }

    @Test
    fun storedProgressRoundTripsAndOldEntriesCountAsSent() {
        val progress = PartProgress(reported = 2, failed = false, sent = 1)
        assertEquals(progress, PartProgressFormat.parse(PartProgressFormat.format(progress)))
        // Written by an older build: never treated as "nothing went out".
        assertEquals(PartProgress(2, false, 2), PartProgressFormat.parse("2:0"))
        assertEquals(null, PartProgressFormat.parse("junk"))
    }
}
