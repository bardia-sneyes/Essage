package com.essage.app.agents

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner

/** Which agent chat is on screen, so its replies don't also ring a notification. */
object ActiveAgentChat {
    @Volatile
    var agentId: Long? = null

    fun isShowing(agentId: Long): Boolean {
        if (this.agentId != agentId) return false
        return ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }
}
