package com.essage.app

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Which thread is on screen right now, so incoming texts for it don't also ring a notification.
 * Set by the conversation screen while it is resumed and not under the app lock cover.
 */
object ActiveConversation {
    @Volatile
    var threadId: Long? = null

    fun isShowing(threadId: Long): Boolean {
        if (this.threadId != threadId) return false
        return ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }
}
