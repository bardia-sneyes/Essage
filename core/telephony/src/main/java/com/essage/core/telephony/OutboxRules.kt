package com.essage.core.telephony

import android.telephony.SmsManager

/** One outgoing SMS row still on its way: in the outbox, or queued. */
internal data class OutgoingSms(
    val id: Long,
    val type: Int,
    val dateMillis: Long,
    /** When it was last handed to the radio (0 when never). */
    val handedOffMillis: Long,
    val errorCode: Int,
    val subscriptionId: Int = -1,
) {
    /** Queued by us after the radio said "no service": nothing of it went out. */
    val isWaiting: Boolean get() = type == SmsType.QUEUED && errorCode == OutboxRules.WAITING_ERROR_CODE
}

/** One outgoing MMS still in the outbox. */
internal data class OutgoingMms(val id: Long, val dateMillis: Long)

/** What one look at the outbox decided. */
internal data class OutboxPlan(
    /** Handed to the radio and no answer in time: failed, but a late "sent" may still correct it. */
    val timedOutSms: List<Long>,
    /** Waited for service too long: failed. */
    val gaveUpSms: List<Long>,
    val timedOutMms: List<Long>,
    /** Waiting for service and due for another try. */
    val retrySms: List<Long>,
    /** Still waiting for service after this look (retried now or not). */
    val waiting: List<Long>,
    /** When to look again, or null when nothing is on its way. */
    val nextCheckMillis: Long?,
)

/**
 * The rules of the outbox, apart from the provider so they can be unit tested.
 *
 * An SMS handed to the radio normally hears back within seconds. With no answer after
 * [SMS_TIMEOUT_MILLIS] it is shown as failed so it can be retried, instead of "Sending" forever.
 * It is never sent again by itself: it may have gone out, and only the user may risk a double.
 *
 * Only when the radio says plainly that nothing went out (no service, radio off) does the message
 * wait ([SmsType.QUEUED] with [WAITING_ERROR_CODE]) and go again by itself, when service comes back
 * or every [WAITING_RETRY_MILLIS], for up to [WAITING_GIVE_UP_MILLIS].
 */
internal object OutboxRules {
    const val SMS_TIMEOUT_MILLIS = 2 * 60 * 1000L

    /** An MMS uploads its pictures first, over mobile data. */
    const val MMS_TIMEOUT_MILLIS = 5 * 60 * 1000L

    const val WAITING_RETRY_MILLIS = 2 * 60 * 1000L
    const val WAITING_GIVE_UP_MILLIS = 30 * 60 * 1000L

    /**
     * Even when the phone reports service again, a message is not tried more often than this:
     * the service state can say "in service" while the radio still refuses, and must not loop.
     */
    const val SERVICE_BACK_MIN_GAP_MILLIS = 15 * 1000L

    /** The provider's standard `error_code` column (Telephony.TextBasedSmsColumns.ERROR_CODE). */
    const val ERROR_CODE_COLUMN = "error_code"

    /**
     * Marks an SMS failed by the timeout or by Cancel while it was with the radio, as opposed to
     * one the radio reported as failed: a genuine "sent" result that turns up late may still
     * correct it (see [SmsStatusWriter.markSendResult]).
     */
    const val SWEEP_ERROR_CODE = 0x5EE9

    /** Marks an SMS we queued ourselves to wait for service; other apps' queued rows are not ours to send. */
    const val WAITING_ERROR_CODE = 0x5EEA

    /** Results that mean the radio never tried: no service, airplane mode, modem down. */
    fun isNoService(resultCode: Int): Boolean = resultCode == SmsManager.RESULT_ERROR_NO_SERVICE ||
        resultCode == SmsManager.RESULT_ERROR_RADIO_OFF ||
        resultCode == SmsManager.RESULT_RADIO_NOT_AVAILABLE

    fun partResult(ok: Boolean, resultCode: Int): PartResult = when {
        ok -> PartResult.Ok
        isNoService(resultCode) -> PartResult.NoService
        else -> PartResult.Failed
    }

    /**
     * Decides what is due at [now]. [serviceBack] retries every waiting message at once (the
     * phone just found service) instead of only those whose last try is old enough.
     */
    fun plan(sms: List<OutgoingSms>, mms: List<OutgoingMms>, now: Long, serviceBack: Boolean = false): OutboxPlan {
        val timedOut = ArrayList<Long>()
        val gaveUp = ArrayList<Long>()
        val retry = ArrayList<Long>()
        val waiting = ArrayList<Long>()
        val timedOutMms = ArrayList<Long>()
        var next = Long.MAX_VALUE
        for (row in sms) {
            if (row.isWaiting) {
                val giveUpAt = row.dateMillis + WAITING_GIVE_UP_MILLIS
                if (now >= giveUpAt) {
                    gaveUp += row.id
                    continue
                }
                val retryAt = row.handedOffMillis + WAITING_RETRY_MILLIS
                val serviceRetry = serviceBack && now - row.handedOffMillis >= SERVICE_BACK_MIN_GAP_MILLIS
                if (serviceRetry || now >= retryAt) {
                    retry += row.id
                    // The radio answers the new try; its own timeout is armed with the outbox row.
                    next = minOf(next, now + SMS_TIMEOUT_MILLIS)
                } else {
                    next = minOf(next, retryAt)
                }
                next = minOf(next, giveUpAt)
                waiting += row.id
            } else {
                // In the outbox (ours or another app's), or queued by another app.
                val deadline = maxOf(row.dateMillis, row.handedOffMillis) + SMS_TIMEOUT_MILLIS
                if (now >= deadline) timedOut += row.id else next = minOf(next, deadline)
            }
        }
        for (row in mms) {
            val deadline = row.dateMillis + MMS_TIMEOUT_MILLIS
            if (now >= deadline) timedOutMms += row.id else next = minOf(next, deadline)
        }
        return OutboxPlan(
            timedOutSms = timedOut,
            gaveUpSms = gaveUp,
            timedOutMms = timedOutMms,
            retrySms = retry,
            waiting = waiting,
            nextCheckMillis = next.takeIf { it != Long.MAX_VALUE },
        )
    }

    /**
     * WHERE clause of a "sent" result: a row that failed for real (another part, say) stays failed,
     * but one that only the timeout or Cancel marked failed is allowed to become sent, because the
     * result was merely late.
     */
    fun sentUpdateSelection(typeColumn: String, errorColumn: String): String =
        "($typeColumn != ${SmsType.FAILED} OR $errorColumn = $SWEEP_ERROR_CODE)"
}
