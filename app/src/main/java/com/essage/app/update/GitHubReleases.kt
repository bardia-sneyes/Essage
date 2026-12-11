package com.essage.app.update

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Plain, anonymous HTTPS calls to GitHub: the latest release of Essage's public repository, and
 * its files. Nothing identifies the phone or the person: no account, no cookies, and a
 * User-Agent of just "Essage", which GitHub's API asks every client to send.
 */
class GitHubReleases(
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val now: () -> Long = System::currentTimeMillis,
) {
    sealed interface Latest {
        /** A new answer: the release's JSON and the ETag to send next time. */
        data class Fresh(val json: String, val etag: String?) : Latest

        /** Unchanged since the ETag sent; GitHub doesn't count this against the rate limit. */
        data object NotModified : Latest
    }

    /** Asks for the latest release, sending [etag] from the last answer so an unchanged one costs nothing. */
    fun latest(etag: String?): Latest = request(URL(LATEST_URL), api = true, etag = etag) { connection ->
        when (connection.responseCode) {
            HttpURLConnection.HTTP_NOT_MODIFIED -> Latest.NotModified
            HttpURLConnection.HTTP_OK -> Latest.Fresh(readText(connection, MAX_JSON_BYTES), connection.getHeaderField("ETag"))
            else -> throw httpError(connection)
        }
    }

    /** A small text file of a release (its checksums), at most [maxBytes]. */
    fun text(url: String, maxBytes: Int = MAX_CHECKSUMS_BYTES): String = request(URL(url), api = false) { connection ->
        if (connection.responseCode != HttpURLConnection.HTTP_OK) throw httpError(connection)
        readText(connection, maxBytes)
    }

    /**
     * Downloads [url] into [part], which must end up exactly [size] bytes. What a dropped download
     * left in [part] is kept and the rest asked for with a Range request; a server that sends the
     * whole file instead starts it over. [onProgress] gets the bytes so far. Cancelling the calling
     * coroutine stops it between chunks.
     */
    suspend fun download(url: String, part: File, size: Long, onProgress: (Long) -> Unit) {
        if (part.length() > size) part.delete()
        for (attempt in 0..1) {
            val have = part.length()
            if (have == size) return
            val resumed = request(URL(url), api = false, range = have.takeIf { it > 0 }) { connection ->
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_PARTIAL -> {
                        val from = contentRangeStart(connection.getHeaderField("Content-Range"))
                        if (from != have) {
                            part.delete()
                            false
                        } else {
                            copy(connection, part, append = true, start = have, size = size, onProgress = onProgress)
                            true
                        }
                    }
                    HttpURLConnection.HTTP_OK -> {
                        copy(connection, part, append = false, start = 0, size = size, onProgress = onProgress)
                        true
                    }
                    REQUESTED_RANGE_NOT_SATISFIABLE -> {
                        part.delete()
                        false
                    }
                    else -> throw httpError(connection)
                }
            }
            if (resumed) break
        }
        // A server that closed early is a dropped connection: what arrived is kept, to resume.
        if (part.length() < size) throw UpdateException(UpdateError.Offline)
        if (part.length() != size) throw UpdateException(UpdateError.Corrupt)
    }

    private suspend fun copy(connection: HttpURLConnection, part: File, append: Boolean, start: Long, size: Long, onProgress: (Long) -> Unit) {
        var done = start
        onProgress(done)
        val input = try {
            connection.inputStream
        } catch (e: IOException) {
            throw classify(e)
        }
        input.use {
            val output = try {
                FileOutputStream(part, append)
            } catch (e: IOException) {
                throw classify(e, writing = true)
            }
            output.use {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    // A read that fails is the network; a write that fails is the disk.
                    val read = try {
                        input.read(buffer)
                    } catch (e: IOException) {
                        throw classify(e)
                    }
                    if (read < 0) break
                    // More than promised: not the file the release lists.
                    if (done + read > size) throw UpdateException(UpdateError.Corrupt)
                    try {
                        output.write(buffer, 0, read)
                    } catch (e: IOException) {
                        throw classify(e, writing = true)
                    }
                    done += read
                    onProgress(done)
                }
                try {
                    output.fd.sync()
                } catch (e: IOException) {
                    throw classify(e, writing = true)
                }
            }
        }
    }

    /**
     * Opens [url] and hands the connection to [block], following up to five redirects by hand
     * (GitHub sends release files to its download host), each over HTTPS only.
     */
    private inline fun <T> request(
        url: URL,
        api: Boolean,
        etag: String? = null,
        range: Long? = null,
        block: (HttpURLConnection) -> T,
    ): T {
        var target = url
        repeat(MAX_REDIRECTS + 1) {
            if (target.protocol != "https") throw UpdateException(UpdateError.BadRelease)
            val connection = try {
                connect(target).apply {
                    instanceFollowRedirects = false
                    useCaches = false
                    connectTimeout = CONNECT_TIMEOUT_MILLIS
                    readTimeout = READ_TIMEOUT_MILLIS
                    setRequestProperty("User-Agent", USER_AGENT)
                    if (api) {
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("X-GitHub-Api-Version", API_VERSION)
                        etag?.let { setRequestProperty("If-None-Match", it) }
                    }
                    range?.let { setRequestProperty("Range", "bytes=$it-") }
                }
            } catch (e: IOException) {
                throw classify(e)
            }
            try {
                val code = try {
                    connection.responseCode
                } catch (e: IOException) {
                    throw classify(e)
                }
                if (code in REDIRECTS) {
                    val location = connection.getHeaderField("Location") ?: throw UpdateException(UpdateError.Http(code))
                    target = try {
                        URL(target, location)
                    } catch (e: java.net.MalformedURLException) {
                        throw UpdateException(UpdateError.BadRelease, e)
                    }
                    return@repeat
                }
                return block(connection)
            } finally {
                connection.disconnect()
            }
        }
        throw UpdateException(UpdateError.Http(HttpURLConnection.HTTP_MOVED_TEMP))
    }

    private fun readText(connection: HttpURLConnection, maxBytes: Int): String = try {
        connection.inputStream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() > maxBytes) throw UpdateException(UpdateError.BadRelease)
            }
            out.toString(Charsets.UTF_8.name())
        }
    } catch (e: IOException) {
        throw classify(e)
    }

    /** A 403 or 429 with no requests left is GitHub's rate limit; it says when it resets. */
    private fun httpError(connection: HttpURLConnection): UpdateException {
        val code = connection.responseCode
        val remaining = connection.getHeaderField("X-RateLimit-Remaining")
        // GitHub's secondary limit is a 403 with Retry-After and requests still left.
        val retryAfterHeader = connection.getHeaderField("Retry-After")
        if (code == TOO_MANY_REQUESTS || (code == HttpURLConnection.HTTP_FORBIDDEN && (remaining == "0" || retryAfterHeader != null))) {
            val reset = connection.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()?.let { it * 1000 }
            val retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()?.let { now() + it * 1000 }
            return UpdateException(UpdateError.RateLimited(retryAfter ?: reset))
        }
        return UpdateException(UpdateError.Http(code))
    }

    companion object {
        const val REPOSITORY = "bardia-sneyes/Essage"
        const val LATEST_URL = "https://api.github.com/repos/$REPOSITORY/releases/latest"
        const val RELEASES_PAGE = "https://github.com/$REPOSITORY/releases"
        const val USER_AGENT = "Essage"
        private const val API_VERSION = "2022-11-28"
        private const val MAX_REDIRECTS = 5
        private const val CONNECT_TIMEOUT_MILLIS = 15_000
        private const val READ_TIMEOUT_MILLIS = 30_000
        private const val MAX_JSON_BYTES = 512 * 1024
        private const val MAX_CHECKSUMS_BYTES = 64 * 1024
        private const val TOO_MANY_REQUESTS = 429
        private const val REQUESTED_RANGE_NOT_SATISFIABLE = 416
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        /** Where a 206 answer starts, from `Content-Range: bytes 100-999/1000`. */
        internal fun contentRangeStart(header: String?): Long? =
            header?.let { Regex("""bytes (\d+)-\d+/(\d+|\*)""").find(it) }?.groupValues?.get(1)?.toLongOrNull()

        /** Network trouble is [UpdateError.Offline]; a failing disk is [UpdateError.NoSpace] or [UpdateError.Storage]. */
        internal fun classify(e: IOException, writing: Boolean = false): UpdateException = when {
            e is UnknownHostException || e is ConnectException || e is NoRouteToHostException ||
                e is InterruptedIOException || e is SocketException || e is SSLException -> UpdateException(UpdateError.Offline, e)
            writing && e.message?.contains("ENOSPC") == true -> UpdateException(UpdateError.NoSpace, e)
            writing -> UpdateException(UpdateError.Storage, e)
            else -> UpdateException(UpdateError.Offline, e)
        }
    }
}
