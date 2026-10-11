package com.essage.core.data

import android.content.Intent
import kotlinx.coroutines.flow.Flow

/**
 * Blocked senders.
 *
 * Phone numbers go to the system block list (BlockedNumberContract), which the default SMS
 * app may read and write; it is shared with the dialer, and since Android 7 the telephony stack
 * itself drops SMS and MMS from those numbers before they reach the app. Sender ids such as
 * "BANK-ALERT", e-mail addresses, and everything when the system list is unavailable (another
 * user profile, not the default SMS app yet) go to a local list instead, which only this app
 * enforces through [shouldDrop].
 *
 * Policy for blocked incoming messages: they are not stored at all (receivers call
 * [shouldDropSms] / [shouldDropMms] before handing the intent to core:telephony), matching the
 * system's own behaviour for the system list.
 */
interface Blocking {

    /** Everything blocked (system list and local list), sorted, re-emitted on change. */
    fun blocked(): Flow<List<String>>

    suspend fun isBlocked(address: String): Boolean

    /** Blocks [address]; returns true when it is blocked afterwards. */
    suspend fun block(address: String): Boolean

    /** Removes [address] from both lists. */
    suspend fun unblock(address: String)

    /** True when the system block list can be used (default SMS app, primary user...). */
    fun isSystemListAvailable(): Boolean

    /**
     * Receiver check: true when a message from [address] must be discarded. Blocking (a provider
     * query); call from the receiver's goAsync worker, not the main thread. Hidden senders
     * (null/blank) are never dropped.
     */
    fun shouldDrop(address: String?): Boolean

    /** [shouldDrop] for the sender of an SMS_DELIVER intent. */
    fun shouldDropSms(intent: Intent): Boolean

    /**
     * [shouldDrop] for the sender of a WAP_PUSH_DELIVER intent (an MMS notification). Delivery
     * and read reports are never dropped.
     */
    fun shouldDropMms(intent: Intent): Boolean
}
