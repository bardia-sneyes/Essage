package com.essage.app.conversation

import com.essage.core.telephony.Message
import com.essage.core.telephony.SimCard

/** Which SIM a reply goes out on. */
object SimChoice {
    /**
     * With two or more active SIMs: the SIM of the newest message in the thread, else the user's
     * preferred SIM, else the system default, else the first slot. With one SIM or none, -1 lets
     * the system pick. Ids of SIMs that are no longer active are skipped at every step.
     */
    fun pick(
        active: List<SimCard>,
        messages: List<Message>,
        preferred: Int,
        systemDefault: Int,
    ): Int {
        if (active.size < 2) return -1
        val ids = active.map { it.subscriptionId }.toSet()
        // A pending MMS notification has no meaningful SIM yet; any real message does.
        val fromThread = messages.lastOrNull { it.subscriptionId in ids && it.pendingDownload == null }?.subscriptionId
        return fromThread
            ?: preferred.takeIf { it in ids }
            ?: systemDefault.takeIf { it in ids }
            ?: active.first().subscriptionId
    }

    /** Short slot name, "SIM 1", "SIM 2". [name] turns the slot number into text (the app language at call sites). */
    fun slotLabel(sim: SimCard, name: (Int) -> String = { "SIM $it" }): String = name(sim.slotIndex + 1)

    /** "SIM 1" markers by subscription id, or empty when there's nothing to tell apart. */
    fun markers(active: List<SimCard>, name: (Int) -> String = { "SIM $it" }): Map<Int, String> =
        if (active.size < 2) emptyMap() else active.associate { it.subscriptionId to slotLabel(it, name) }

    /** The SIM after [current], wrapping around; for a chip that cycles on tap. */
    fun next(active: List<SimCard>, current: Int): Int {
        if (active.isEmpty()) return -1
        val index = active.indexOfFirst { it.subscriptionId == current }
        return active[(index + 1).mod(active.size)].subscriptionId
    }
}
