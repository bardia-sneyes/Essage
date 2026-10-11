package com.essage.app

import com.essage.core.telephony.OutgoingAttachment

/**
 * Pictures and videos shared into Essage, parked while the user picks who gets them. The
 * conversation screen opened from that share takes them into its composer.
 */
object PendingShare {
    @Volatile
    private var attachments: List<OutgoingAttachment> = emptyList()

    @Synchronized
    fun put(items: List<OutgoingAttachment>) {
        attachments = items
    }

    /** Returns what was shared and forgets it, so it lands in one thread only. */
    @Synchronized
    fun take(): List<OutgoingAttachment> = attachments.also { attachments = emptyList() }
}
