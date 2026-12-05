package com.essage.app.linkpreview

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import android.util.LruCache
import com.essage.app.settings.LinkPreviews as LinkPreviewsSetting
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A preview ready to draw: the page's details and its picture on disk, when it has one. */
data class LoadedPreview(val preview: LinkPreview, val image: File?)

/**
 * Fetches link cards (the page's title, a line and its picture) and keeps them in memory and on
 * disk, so a thread opened again shows its cards at once. Only public web pages are fetched:
 * addresses on the phone's own network are never asked. A page that has no card is remembered
 * too, and asked again a day later.
 */
class LinkPreviews(
    context: Context,
    private val setting: () -> LinkPreviewsSetting,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "link_previews")
    private val memory = LruCache<String, Result>(MEMORY_ENTRIES)
    private val inFlight = ConcurrentHashMap<String, Deferred<Result?>>()
    private val network = Semaphore(PARALLEL)
    private val failedAt = ConcurrentHashMap<String, Long>()

    /**
     * A preview, or none (the page has no card). [transient] marks a failure that may pass (offline,
     * timeout, server error): it is not remembered, so the card is tried again later.
     */
    private class Result(val loaded: LoadedPreview?, val transient: Boolean = false)

    /** What is already in memory for [url]: drawn on the first frame without waiting. */
    fun peek(url: String): LoadedPreview? = memory.get(url)?.loaded

    /** Whether cards may be fetched now (the setting, and Wi-Fi for "Wi-Fi only"). */
    fun enabled(): Boolean = when (setting()) {
        LinkPreviewsSetting.Off -> false
        LinkPreviewsSetting.On -> true
        LinkPreviewsSetting.WifiOnly -> app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false
    }

    /** The card for [url] from memory, disk or the web; null when there is none or fetching is off. */
    suspend fun load(url: String): LoadedPreview? {
        memory.get(url)?.let { return it.loaded }
        // Lazy, so it cannot finish (and try to remove itself) before it is in the map.
        var created = false
        val job = inFlight.computeIfAbsent(url) {
            created = true
            scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) { resolve(url) }
        }
        if (created) {
            job.invokeOnCompletion { inFlight.remove(url, job) }
            job.start()
        }
        return job.await()?.loaded
    }

    private suspend fun resolve(url: String): Result? {
        val key = hash(url)
        readDisk(key, url)?.let {
            memory.put(url, it)
            return it
        }
        if (!enabled()) return null
        val failed = failedAt[url]
        if (failed != null) {
            if (System.currentTimeMillis() - failed < RETRY_TRANSIENT_MILLIS) return null
            failedAt.remove(url)
        }
        val result = network.withPermit { fetch(url, key) }
        if (result.transient) {
            // Not cached: offline or a bad moment must not hide the card for a day. Only a short
            // pause, so scrolling does not ask the network again and again.
            failedAt[url] = System.currentTimeMillis()
            return null
        }
        memory.put(url, result)
        writeDisk(key, result)
        return result
    }

    private suspend fun fetch(url: String, key: String): Result = withContext(Dispatchers.IO) {
        try {
            val page = get(url, MAX_PAGE_BYTES, accept = "text/html,application/xhtml+xml") ?: return@withContext Result(null)
            if (!page.contentType.contains("html")) return@withContext Result(null)
            val head = String(page.bytes, Charsets.ISO_8859_1)
            val charset = page.charset ?: LinkPreviewParser.declaredCharset(head)
            val html = String(page.bytes, charsetOf(charset))
            val preview = LinkPreviewParser.parse(html, page.finalUrl).copy(url = url)
            if (!preview.hasContent) return@withContext Result(null)
            val image = preview.imageUrl?.let { downloadImage(it, key) }
            Result(LoadedPreview(preview, image))
        } catch (e: IOException) {
            Log.i(TAG, "No preview for a link: ${e.javaClass.simpleName}")
            Result(null, transient = true)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Link preview failed", e)
            Result(null)
        }
    }

    private fun downloadImage(url: String, key: String): File? = try {
        // A picture over the cap is no picture: a cut-off file would not decode.
        val body = get(url, MAX_IMAGE_BYTES, accept = "image/*", allowTruncated = false)
        if (body == null || !body.contentType.startsWith("image/") || body.bytes.isEmpty()) {
            null
        } else {
            dir.mkdirs()
            File(dir, "$key.img").also { it.writeBytes(body.bytes) }
        }
    } catch (e: IOException) {
        null
    }

    private class Body(val bytes: ByteArray, val contentType: String, val charset: String?, val finalUrl: String)

    /**
     * GETs [url], following redirects by hand so every hop is checked; null on a refusal. Throws
     * [IOException] when the web could not be reached or answered with a server error, or when it
     * took longer than [TOTAL_MILLIS] in all. A body over [maxBytes] is cut there when
     * [allowTruncated] is set, and refused (null) otherwise.
     */
    private fun get(url: String, maxBytes: Int, accept: String, allowTruncated: Boolean = true): Body? {
        val deadline = System.nanoTime() + TOTAL_MILLIS * 1_000_000L
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            if (System.nanoTime() - deadline > 0) throw IOException("Took too long")
            val target = URL(current)
            if (target.protocol != "https" && target.protocol != "http") return null
            if (!isPublic(target.host)) return null
            val connection = target.openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                connection.setRequestProperty("User-Agent", USER_AGENT)
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag())
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location") ?: return null
                    current = URL(target, location).toString()
                    return@repeat
                }
                if (code >= 500) throw IOException("Server error $code")
                if (code !in 200..299) return null
                if (!allowTruncated && connection.contentLengthLong > maxBytes) return null
                val type = connection.contentType.orEmpty().lowercase()
                val charset = type.substringAfter("charset=", "").trim().trim('"').ifEmpty { null }
                val bytes = connection.inputStream.use { readAtMost(it, maxBytes, deadline, allowTruncated) } ?: return null
                return Body(bytes, type, charset, connection.url.toString())
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun readDisk(key: String, url: String): Result? {
        val file = File(dir, "$key.json")
        if (!file.isFile) return null
        return try {
            val json = JSONObject(file.readText())
            val age = System.currentTimeMillis() - json.optLong("at")
            val empty = json.optBoolean("none")
            if (age > if (empty) RETRY_EMPTY_MILLIS else KEEP_MILLIS) return null
            if (empty) return Result(null)
            val image = File(dir, "$key.img").takeIf { json.optBoolean("img") && it.isFile }
            Result(
                LoadedPreview(
                    LinkPreview(
                        url = url,
                        title = json.optString("t").ifEmpty { null },
                        description = json.optString("d").ifEmpty { null },
                        imageUrl = json.optString("i").ifEmpty { null },
                        siteName = json.optString("s").ifEmpty { null },
                    ),
                    image,
                ),
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun writeDisk(key: String, result: Result) {
        try {
            dir.mkdirs()
            val json = JSONObject().put("at", System.currentTimeMillis())
            val loaded = result.loaded
            if (loaded == null) {
                json.put("none", true)
            } else {
                json.put("t", loaded.preview.title.orEmpty())
                    .put("d", loaded.preview.description.orEmpty())
                    .put("i", loaded.preview.imageUrl.orEmpty())
                    .put("s", loaded.preview.siteName.orEmpty())
                    .put("img", loaded.image != null)
            }
            File(dir, "$key.json").writeText(json.toString())
        } catch (e: IOException) {
            Log.w(TAG, "Could not save a link preview", e)
        }
    }

    companion object {
        private const val TAG = "LinkPreviews"
        private const val MEMORY_ENTRIES = 200
        private const val PARALLEL = 3
        private const val MAX_REDIRECTS = 5
        private const val TIMEOUT_MILLIS = 6_000
        private const val TOTAL_MILLIS = 12_000L
        private const val RETRY_TRANSIENT_MILLIS = 60_000L
        private const val MAX_PAGE_BYTES = 512 * 1024
        private const val MAX_IMAGE_BYTES = 2 * 1024 * 1024
        private const val KEEP_MILLIS = 7L * 24 * 60 * 60 * 1000
        private const val RETRY_EMPTY_MILLIS = 24L * 60 * 60 * 1000
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Essage-LinkPreview"

        /** Public internet only: nothing on the phone itself or its local network. */
        internal fun isPublic(host: String?): Boolean {
            if (host.isNullOrBlank()) return false
            val lower = host.lowercase()
            if (lower == "localhost" || lower.endsWith(".local") || lower.endsWith(".internal") || lower.endsWith(".lan")) return false
            // A failed lookup throws: offline looks the same as a bad name, so it is not final.
            val addresses = InetAddress.getAllByName(host)
            return addresses.isNotEmpty() && addresses.none {
                it.isLoopbackAddress || it.isSiteLocalAddress || it.isLinkLocalAddress || it.isAnyLocalAddress ||
                    it.isMulticastAddress || isCarrierGradeNat(it) || isUniqueLocalV6(it)
            }
        }

        private fun isCarrierGradeNat(address: InetAddress): Boolean {
            val b = address.address
            return b.size == 4 && (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 64
        }

        private fun isUniqueLocalV6(address: InetAddress): Boolean {
            val b = address.address
            return b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC
        }

        private fun hash(url: String): String =
            MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

        private fun charsetOf(name: String?): Charset = try {
            if (name == null) Charsets.UTF_8 else Charset.forName(name)
        } catch (e: Exception) {
            Charsets.UTF_8
        }

        /**
         * Reads up to [max] bytes of [stream], giving up with [IOException] once the [deadline]
         * (a [System.nanoTime] value) has passed, since the read timeout only covers one read. When the
         * stream holds more than [max]: the first [max] bytes if [allowTruncated], otherwise null.
         */
        internal fun readAtMost(stream: InputStream, max: Int, deadline: Long, allowTruncated: Boolean): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                if (System.nanoTime() - deadline > 0) throw IOException("Took too long")
                if (out.size() >= max) {
                    return if (allowTruncated || stream.read() < 0) out.toByteArray() else null
                }
                val n = stream.read(buffer, 0, minOf(buffer.size, max - out.size()))
                if (n < 0) return out.toByteArray()
                out.write(buffer, 0, n)
            }
        }
    }
}
