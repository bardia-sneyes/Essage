package com.essage.app.update

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** What the fake server answers: a status, headers and a body; [dropAfter] cuts the body off with an IOException. */
data class FakeResponse(
    val code: Int,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray = ByteArray(0),
    val dropAfter: Int? = null,
)

/** A request the fake server saw: where to and with which headers. */
data class FakeRequest(val url: String, val headers: Map<String, String>)

/** Stands in for GitHub: [handler] answers each request; every request is kept in [requests]. */
class FakeGitHub(private val handler: (FakeRequest) -> FakeResponse) {
    val requests = mutableListOf<FakeRequest>()

    val releases = GitHubReleases(connect = { url -> Connection(url) }, now = { NOW })

    private inner class Connection(url: URL) : HttpURLConnection(url) {
        private val sent = linkedMapOf<String, String>()
        private val response: FakeResponse by lazy {
            val request = FakeRequest(url.toString(), sent.toMap())
            requests += request
            handler(request)
        }

        override fun setRequestProperty(key: String, value: String) {
            sent[key] = value
        }

        override fun getResponseCode(): Int = response.code

        override fun getHeaderField(name: String): String? =
            response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

        override fun getInputStream(): InputStream {
            val body = response.body
            val drop = response.dropAfter ?: return ByteArrayInputStream(body)
            return object : InputStream() {
                private var at = 0

                override fun read(): Int {
                    if (at >= drop) throw IOException("connection reset")
                    return if (at < body.size) body[at++].toInt() and 0xFF else -1
                }
            }
        }

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
    }

    companion object {
        const val NOW = 1_800_000_000_000L
    }
}
