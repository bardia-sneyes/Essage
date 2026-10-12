package com.essage.app.inbox

import com.essage.core.agents.AgentThread

/** The inbox's list below the pinned block: texts and agents in one timeline, newest first. */
internal object InboxRows {
    sealed interface Run {
        /** Consecutive text threads, drawn together so they keep their swipes and stagger. */
        data class Threads(val items: List<InboxItem>) : Run

        data class Agent(val thread: AgentThread) : Run
    }

    /** [items] are newest first already; agents slot in by their latest message. */
    fun merge(items: List<InboxItem>, agents: List<AgentThread>): List<Run> {
        if (agents.isEmpty()) return if (items.isEmpty()) emptyList() else listOf(Run.Threads(items))
        val sortedAgents = agents.sortedByDescending { it.sortMillis }
        val out = ArrayList<Run>()
        val pending = ArrayList<InboxItem>()
        fun flush() {
            if (pending.isNotEmpty()) {
                out += Run.Threads(pending.toList())
                pending.clear()
            }
        }
        var a = 0
        for (item in items) {
            while (a < sortedAgents.size && sortedAgents[a].sortMillis >= item.sortMillis) {
                flush()
                out += Run.Agent(sortedAgents[a++])
            }
            pending += item
        }
        flush()
        while (a < sortedAgents.size) out += Run.Agent(sortedAgents[a++])
        return out
    }
}
