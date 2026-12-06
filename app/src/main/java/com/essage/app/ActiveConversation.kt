package com.essage.app

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner

/**
 * Which threads are on screen right now, so incoming texts for them don't also ring a notification.
 * Each screen that shows a thread reports itself while it is resumed and not under the app lock
 * cover, keyed by its owner (its activity): two activities (the app and a bubble) can show
 * different threads at once, and one closing never hides the other's thread.
 */
object ActiveConversation {
    private val visible = HashSet<Pair<Any, Long>>()

    /** [owner] (its activity) now shows [threadId]. */
    @Synchronized
    fun show(owner: Any, threadId: Long) {
        visible += owner to threadId
    }

    /** [owner] stopped showing [threadId]. */
    @Synchronized
    fun hide(owner: Any, threadId: Long) {
        visible -= owner to threadId
    }

    @Synchronized
    internal fun isVisible(threadId: Long): Boolean = visible.any { it.second == threadId }

    fun isShowing(threadId: Long): Boolean {
        if (!isVisible(threadId)) return false
        return ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
    }
}
