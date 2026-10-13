package com.essage.core.agents.net

import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** A failure talking to an agent, with a [message] fit to show the user as is. */
class AgentException(
    message: String,
    val reason: Reason,
    cause: Throwable? = null,
) : IOException(message, cause) {
    enum class Reason { Unreachable, NotTailnet, Auth, NotFound, Busy, Server, Protocol }
}

/** One HTTP exchange with an agent: plain [HttpURLConnection], JSON in, a stream or JSON out. */
internal object AgentHttp {
    const val CONNECT_TIMEOUT_MS = 10_000

    /** Time to the first byte of a reply; agents can think for a while before they answer. */
    const val READ_TIMEOUT_MS = 180_000

    /**
     * Sends the request and returns the open connection once a 2xx status is in, so the caller
     * can stream the body. Any other status becomes an [AgentException] with a readable message.
     */
    fun open(
        url: String,
        method: String,
        token: String?,
        body: Any? = null,
        accept: String = "application/json",
        readTimeoutMs: Int = READ_TIMEOUT_MS,
        headers: Map<String, String> = emptyMap(),
        /** Gets the connection before it connects, so a cancel can drop it mid-way (see [IoHook]). */
        hook: IoHook? = null,
    ): HttpURLConnection {
        val host = try {
            URL(url).host
        } catch (e: Exception) {
            throw AgentException("That address doesn't look right.", AgentException.Reason.Protocol, e)
        }
        val connection = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = readTimeoutMs
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "Essage")
                // A token that is already a whole credential ("Basic …", OpenCode) goes as is.
                if (!token.isNullOrBlank()) setRequestProperty("Authorization", if (token.startsWith("Basic ")) token else "Bearer $token")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                hook?.attach(this)
                if (body != null) {
                    doOutput = true
                    val bytes = Json.write(body).toByteArray(Charsets.UTF_8)
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setFixedLengthStreamingMode(bytes.size)
                    outputStream.use { it.write(bytes) }
                }
            }
        } catch (e: IOException) {
            throw describe(e, host)
        }
        val status = try {
            connection.responseCode
        } catch (e: IOException) {
            connection.disconnect()
            throw describe(e, host)
        }
        if (status in 200..299) return connection
        val detail = try {
            connection.errorStream?.use { readSmall(it) }
        } catch (e: IOException) {
            null
        }
        connection.disconnect()
        throw statusError(status, host, url, detail)
    }

    /** [open] + read the whole (small) JSON body. */
    fun json(
        url: String,
        method: String,
        token: String?,
        body: Any? = null,
        readTimeoutMs: Int = 20_000,
        headers: Map<String, String> = emptyMap(),
        hook: IoHook? = null,
    ): Any? {
        val connection = open(url, method, token, body, readTimeoutMs = readTimeoutMs, headers = headers, hook = hook)
        val host = connection.url.host
        val text = try {
            connection.inputStream.use { readSmall(it) }
        } catch (e: IOException) {
            throw describe(e, host)
        } finally {
            connection.disconnect()
        }
        if (text.isBlank()) return null
        return try {
            Json.parse(text)
        } catch (e: Json.SyntaxError) {
            throw AgentException("$host answered with something that isn't JSON.", AgentException.Reason.Protocol, e)
        }
    }

    private fun readSmall(input: InputStream): String {
        val bytes = input.readNBytesCompat(MAX_BODY)
        return String(bytes, Charsets.UTF_8)
    }

    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    fun describe(e: IOException, host: String): AgentException = when (e) {
        is AgentException -> e
        is UnknownHostException -> AgentException(
            "Couldn't find $host. Is Tailscale on, on this phone?",
            AgentException.Reason.Unreachable,
            e,
        )
        is SocketTimeoutException -> AgentException(
            "$host took too long to answer.",
            AgentException.Reason.Unreachable,
            e,
        )
        is ConnectException, is NoRouteToHostException -> AgentException(
            "Can't reach $host. Check that Tailscale is connected and the agent is running.",
            AgentException.Reason.Unreachable,
            e,
        )
        is SSLException -> AgentException(
            "Secure connection to $host failed. With tailscale serve, use the https://…ts.net address.",
            AgentException.Reason.Unreachable,
            e,
        )
        else -> AgentException(
            "Lost the connection to $host.",
            AgentException.Reason.Unreachable,
            e,
        )
    }

    private fun statusError(status: Int, host: String, url: String, detail: String?): AgentException {
        val said = detail?.let(::errorText)
        val path = try {
            URL(url).path
        } catch (e: Exception) {
            url
        }
        return when (status) {
            401, 403 -> AgentException("$host refused the token.", AgentException.Reason.Auth)
            404 -> AgentException(
                "Nothing answers at $path on $host. Check the address and the agent type." + (said?.let { " ($it)" } ?: ""),
                AgentException.Reason.NotFound,
            )
            429 -> AgentException("$host is busy right now. Try again in a moment.", AgentException.Reason.Busy)
            else -> AgentException(
                said?.let { "$host: $it" } ?: "$host answered with an error ($status).",
                if (status >= 500) AgentException.Reason.Server else AgentException.Reason.Protocol,
            )
        }
    }

    /** The message in an error body: OpenAI's `{"error": {"message": ...}}`, ours `{"error": "..."}`, or plain text. */
    internal fun errorText(body: String): String? {
        val parsed = Json.parseObject(body)
        if (parsed != null) {
            parsed.obj("error")?.str("message")?.let { return it.take(MAX_ERROR) }
            parsed.str("error")?.let { return it.take(MAX_ERROR) }
            parsed.str("message")?.let { return it.take(MAX_ERROR) }
            return null
        }
        return body.trim().takeIf { it.isNotEmpty() && !it.startsWith("<") }?.lineSequence()?.first()?.take(MAX_ERROR)
    }

    private const val MAX_BODY = 1 shl 20
    private const val MAX_ERROR = 300
}
