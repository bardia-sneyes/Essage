package com.essage.core.telephony

import android.app.Activity
import android.telephony.SmsManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxRulesTest {

    private val now = 10_000_000L
    private val minute = 60_000L

    private fun outbox(id: Long, handedOffAgo: Long) =
        OutgoingSms(id, SmsType.OUTBOX, dateMillis = now - handedOffAgo, handedOffMillis = now - handedOffAgo, errorCode = 0)

    private fun waiting(id: Long, queuedAgo: Long, triedAgo: Long) = OutgoingSms(
        id, SmsType.QUEUED, dateMillis = now - queuedAgo, handedOffMillis = now - triedAgo,
        errorCode = OutboxRules.WAITING_ERROR_CODE, subscriptionId = 2,
    )

    @Test
    fun onlyNoServiceResultsLetAMessageWait() {
        assertTrue(OutboxRules.isNoService(SmsManager.RESULT_ERROR_NO_SERVICE))
        assertTrue(OutboxRules.isNoService(SmsManager.RESULT_ERROR_RADIO_OFF))
        assertTrue(OutboxRules.isNoService(SmsManager.RESULT_RADIO_NOT_AVAILABLE))
        // It may have reached the network: never sent again by itself.
        assertFalse(OutboxRules.isNoService(SmsManager.RESULT_ERROR_GENERIC_FAILURE))
        assertFalse(OutboxRules.isNoService(SmsManager.RESULT_ERROR_LIMIT_EXCEEDED))
        assertEquals(PartResult.Ok, OutboxRules.partResult(true, Activity.RESULT_OK))
        assertEquals(PartResult.NoService, OutboxRules.partResult(false, SmsManager.RESULT_ERROR_NO_SERVICE))
        assertEquals(PartResult.Failed, OutboxRules.partResult(false, SmsManager.RESULT_ERROR_GENERIC_FAILURE))
    }

    @Test
    fun aMessageWithNoAnswerTimesOutAndIsNeverResent() {
        val plan = OutboxRules.plan(listOf(outbox(1, 3 * minute), outbox(2, 30_000)), emptyList(), now)
        assertEquals(listOf(1L), plan.timedOutSms)
        assertEquals(emptyList<Long>(), plan.retrySms)
        // The younger one is looked at again when its own two minutes are up.
        assertEquals(now - 30_000 + OutboxRules.SMS_TIMEOUT_MILLIS, plan.nextCheckMillis)
    }

    @Test
    fun theTimeoutCountsFromTheLastHandOffNotTheFirstWrite() {
        val retried = OutgoingSms(1, SmsType.OUTBOX, dateMillis = now - 20 * minute, handedOffMillis = now - 30_000, errorCode = 0)
        assertEquals(emptyList<Long>(), OutboxRules.plan(listOf(retried), emptyList(), now).timedOutSms)
    }

    @Test
    fun anotherAppsQueuedRowIsTimedOutNotSent() {
        val foreign = OutgoingSms(1, SmsType.QUEUED, dateMillis = now - 5 * minute, handedOffMillis = 0, errorCode = 0)
        val plan = OutboxRules.plan(listOf(foreign), emptyList(), now)
        assertEquals(listOf(1L), plan.timedOutSms)
        assertEquals(emptyList<Long>(), plan.retrySms)
    }

    @Test
    fun aWaitingMessageIsRetriedOnSchedule() {
        val early = OutboxRules.plan(listOf(waiting(1, 5 * minute, 30_000)), emptyList(), now)
        assertEquals(emptyList<Long>(), early.retrySms)
        assertEquals(listOf(1L), early.waiting)
        assertEquals(now - 30_000 + OutboxRules.WAITING_RETRY_MILLIS, early.nextCheckMillis)

        val due = OutboxRules.plan(listOf(waiting(1, 5 * minute, 3 * minute)), emptyList(), now)
        assertEquals(listOf(1L), due.retrySms)
    }

    @Test
    fun serviceComingBackRetriesAtOnceButNotInALoop() {
        val plan = OutboxRules.plan(listOf(waiting(1, 5 * minute, 30_000)), emptyList(), now, serviceBack = true)
        assertEquals(listOf(1L), plan.retrySms)
        val justTried = OutboxRules.plan(listOf(waiting(1, 5 * minute, 5_000)), emptyList(), now, serviceBack = true)
        assertEquals(emptyList<Long>(), justTried.retrySms)
    }

    @Test
    fun aMessageWaitingTooLongGivesUp() {
        val plan = OutboxRules.plan(listOf(waiting(1, 31 * minute, 3 * minute)), emptyList(), now, serviceBack = true)
        assertEquals(listOf(1L), plan.gaveUpSms)
        assertEquals(emptyList<Long>(), plan.retrySms)
        assertEquals(emptyList<Long>(), plan.waiting)
    }

    @Test
    fun mmsGetsLongerThanSms() {
        val plan = OutboxRules.plan(
            emptyList(),
            listOf(OutgoingMms(1, now - 3 * minute), OutgoingMms(2, now - 6 * minute)),
            now,
        )
        assertEquals(listOf(2L), plan.timedOutMms)
        assertEquals(now - 3 * minute + OutboxRules.MMS_TIMEOUT_MILLIS, plan.nextCheckMillis)
    }

    @Test
    fun nothingOnItsWayNeedsNoCheck() {
        assertNull(OutboxRules.plan(emptyList(), emptyList(), now).nextCheckMillis)
    }
}
