package com.essage.app.notifications

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.essage.app.R

/**
 * Downloads the user started from a "picture message waiting" notification. The notification
 * stays up until the result is known: a downloaded picture arrives as an ordinary message (see
 * [landed]), a failed download comes back as a fresh "waiting" notification (see [failed]).
 * In memory only: the result arrives in the same process that started the download.
 */
object PendingMmsDownloads {
    /** The waiting notification a download was started from. */
    data class Request(val tag: String, val id: Int, val threadId: Long)

    private val requests = HashMap<Long, Request>()

    /** The user tapped Download on the waiting MMS [messageId] in [threadId]. */
    fun request(messageId: Long, threadId: Long, tag: String, id: Int) {
        synchronized(requests) { requests[messageId] = Request(tag, id, threadId) }
    }

    /** True when the user had asked for [messageId], which has now failed. */
    fun failed(messageId: Long): Boolean = synchronized(requests) { requests.remove(messageId) } != null

    /**
     * A picture message landed in [threadId]: the requests that were waiting on this thread are
     * done. Their notifications can go.
     */
    fun landed(threadId: Long): List<Request> = synchronized(requests) {
        val done = requests.filterValues { it.threadId == threadId }.keys
        done.mapNotNull { requests.remove(it) }
    }

    /** Tells the user the picture did not come, and that tapping the notification tries again. */
    fun showRetryMessage(context: Context) {
        val app = context.applicationContext
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(app, app.getString(R.string.notify_download_failed), Toast.LENGTH_LONG).show()
        }
    }
}
