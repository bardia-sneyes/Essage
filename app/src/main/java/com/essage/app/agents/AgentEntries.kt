package com.essage.app.agents

import com.essage.core.agents.AgentMessage
import com.essage.core.agents.Role
import java.util.Calendar

/** A row of an agent chat. */
sealed interface AgentEntry {
    val key: String

    data class Day(val millis: Long) : AgentEntry {
        override val key = "day-$millis"
    }

    data class Bubble(
        val message: AgentMessage,
        /** First of a run from one side: a little more room above. */
        val startsRun: Boolean,
        /** Last of a run: the time shows under it. */
        val endsRun: Boolean,
    ) : AgentEntry {
        override val key = "m-${message.id}"
    }

    /** The agent is working and nothing of its reply has arrived yet. */
    data object Typing : AgentEntry {
        override val key = "typing"
    }
}

object AgentEntries {
    private const val RUN_GAP_MS = 5 * 60_000L

    /** Rows newest first (for a reversed list), with day separators and runs worked out. */
    fun build(messages: List<AgentMessage>, typing: Boolean): List<AgentEntry> {
        val out = ArrayList<AgentEntry>(messages.size + 8)
        var previousDay: Int? = null
        messages.forEachIndexed { index, message ->
            val day = dayOf(message.createdAt)
            if (day != previousDay) out += AgentEntry.Day(message.createdAt)
            previousDay = day
            val before = messages.getOrNull(index - 1)
            val after = messages.getOrNull(index + 1)
            out += AgentEntry.Bubble(
                message = message,
                startsRun = before == null || !sameRun(before, message),
                endsRun = after == null || !sameRun(message, after) || dayOf(after.createdAt) != day,
            )
        }
        if (typing) out += AgentEntry.Typing
        return out.asReversed()
    }

    private fun side(message: AgentMessage) = when (message.role) {
        Role.User -> 0
        Role.Assistant -> 1
        else -> 2
    }

    private fun sameRun(a: AgentMessage, b: AgentMessage): Boolean =
        side(a) == side(b) && side(a) != 2 && b.createdAt - a.createdAt < RUN_GAP_MS

    private fun dayOf(millis: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }
}
