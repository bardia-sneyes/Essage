package com.essage.core.telephony

/** Small pure rules of the SMS path, kept apart from the provider code so they can be unit tested. */
internal object SmsRules {

    /**
     * TP-PID 0x41..0x47 are "replace short message type 1..7": the new message takes the place of
     * the earlier one from the same sender with the same PID (voicemail counters, balance updates).
     */
    fun isReplaceType(protocolIdentifier: Int): Boolean = protocolIdentifier in 0x41..0x47

    /**
     * The SIM a message really goes out on: the one asked for, else the system default SMS SIM,
     * else the only active SIM; -1 when the system has to ask. Recording this up front avoids rows
     * with an unknown subscription id.
     */
    fun effectiveSubscriptionId(requested: Int, defaultId: Int, activeIds: List<Int>): Int = when {
        requested >= 0 -> requested
        defaultId >= 0 -> defaultId
        activeIds.size == 1 -> activeIds[0]
        else -> -1
    }

    /**
     * WHERE clause of a "sent" result: a row that failed for real (another part, say) stays failed,
     * but one that only the startup sweep marked failed (see [StuckOutbox]) is allowed to become
     * sent, because the result was merely late.
     */
    fun sentUpdateSelection(typeColumn: String, errorColumn: String): String =
        "($typeColumn != ${SmsType.FAILED} OR $errorColumn = ${StuckOutbox.SWEEP_ERROR_CODE})"
}
