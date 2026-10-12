package com.essage.core.agents.net

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection

/**
 * Lets a coroutine cancel blocking [HttpURLConnection] I/O: a blocked read never notices a
 * cancelled coroutine, but it does end when the connection is dropped from another thread.
 */
class IoHook {
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var cancelled = false

    val isCancelled: Boolean get() = cancelled

    fun attach(connection: HttpURLConnection) {
        this.connection = connection
        if (cancelled) connection.disconnect()
    }

    fun cancel() {
        cancelled = true
        connection?.disconnect()
    }
}

/** Runs blocking connection work on the IO dispatcher, dropping the connection when cancelled. */
internal suspend fun <T> cancellableIo(block: (IoHook) -> T): T = coroutineScope {
    val hook = IoHook()
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            hook.cancel()
        }
    }
    try {
        withContext(Dispatchers.IO) {
            try {
                block(hook)
            } catch (e: java.io.IOException) {
                // The connection broke because we dropped it: that is a cancel, not a failure.
                if (hook.isCancelled) throw kotlinx.coroutines.CancellationException("Cancelled").apply { initCause(e) }
                throw e
            }
        }
    } finally {
        watcher.cancel()
    }
}
