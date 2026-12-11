package com.essage.core.data

import android.content.Intent
import com.essage.core.telephony.OutgoingAttachment
import kotlinx.coroutines.flow.Flow

enum class ScheduledState {
    /** Waiting for its time. */
    Pending,

    /** Being handed to the radio right now. */
    Sending,

    /** Sending threw, or the app died mid-send (it is never retried automatically). */
    Failed,

    /**
     * The phone was off or the app could not run until more than [ScheduledMessages.maxLatenessMillis]
     * after the time; not sent so a stale message doesn't go out. The user can send or reschedule.
     */
    Missed,
}

/** An attachment copied into app storage at scheduling time. */
data class ScheduledAttachment(
    /** file:// URI inside the app's private storage. */
    val uri: String,
    val contentType: String,
    val name: String?,
)

data class ScheduledMessage(
    val id: Long,
    val addresses: List<String>,
    val text: String,
    val attachments: List<ScheduledAttachment>,
    /** Absolute time (UTC epoch millis); time zone changes don't move it. */
    val sendAtMillis: Long,
    /** SIM to send from, -1 for the default. */
    val subscriptionId: Int,
    val state: ScheduledState,
    val createdAtMillis: Long,
    /** Why it failed, for display. */
    val error: String?,
) {
    /** [ParticipantKey] of the recipients, to show the message inside the right conversation. */
    val participantKey: String get() = ParticipantKey.of(addresses)
}

/**
 * Messages to send later. Rows live in the module database; one AlarmManager alarm is kept for
 * the earliest pending one and re-armed after every change, after reboot and after an app update.
 * A message is sent at most once: it is claimed (Pending -> Sending) in one SQL update before
 * sending, and one found still Sending after a process restart is marked Failed, not resent.
 * Sent messages are removed from this list (they are in the conversation now).
 */
interface ScheduledMessages {

    /** How late a message may still go out after its time (e.g. phone was off): 24 h. */
    val maxLatenessMillis: Long

    /** Everything not sent yet, soonest first. */
    fun all(): Flow<List<ScheduledMessage>>

    /** The scheduled messages of one conversation (matched by participant key). */
    fun forAddresses(addresses: List<String>): Flow<List<ScheduledMessage>>

    /**
     * Schedules [text] (and [attachments], copied into app storage now so the source URI may
     * go away) to [addresses] at [sendAtMillis]. A time in the past sends right away.
     * One recipient and no attachment goes out as SMS, anything else as one (group) MMS.
     */
    suspend fun schedule(
        addresses: List<String>,
        text: String,
        sendAtMillis: Long,
        attachments: List<OutgoingAttachment> = emptyList(),
        subscriptionId: Int = -1,
    ): ScheduledMessage

    /**
     * Changes text and/or time of a message not sent yet. A Failed or Missed one becomes
     * Pending again. Returns null when it no longer exists or is being sent.
     *
     * @throws IllegalArgumentException when [text] is blank and the message has no attachments
     *   (it would have nothing to send); nothing changes then.
     */
    suspend fun update(id: Long, text: String? = null, sendAtMillis: Long? = null): ScheduledMessage?

    /** Deletes it (and its copied attachments) unless it is being sent right now. */
    suspend fun cancel(id: Long): Boolean {
        discard(withdraw(id) ?: return false)
        return true
    }

    /**
     * Takes it off the queue like [cancel], but so that it can come back: until [putBack] or
     * [discard] its copied attachments are kept. It can't go out meanwhile. Null when it no longer
     * exists or is being sent. One neither put back nor discarded is cleaned up when the app next starts.
     */
    suspend fun withdraw(id: Long): ScheduledMessage?

    /** Undoes [withdraw]: [message] is back as it was. One whose time came meanwhile goes out right away. */
    suspend fun putBack(message: ScheduledMessage)

    /** Ends the chance to [putBack] a withdrawn [message]: its copied attachments are deleted. */
    suspend fun discard(message: ScheduledMessage)

    /** Sends now regardless of its time (also for Failed / Missed). */
    suspend fun sendNow(id: Long): Boolean

    /**
     * Sends what is due, marks interrupted sends Failed and arms the alarm for the next one.
     * Called by the boot / update receivers and at start-up; safe to call any time.
     */
    suspend fun rearm()

    /** False when the user denied exact alarms: messages may then go out a few minutes late. */
    fun canScheduleExact(): Boolean

    /** Settings screen where the user allows exact alarms, or null when not needed (< Android 12). */
    fun exactAlarmSettingsIntent(): Intent?
}
