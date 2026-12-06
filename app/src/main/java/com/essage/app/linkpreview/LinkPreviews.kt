package com.essage.app.linkpreview

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import android.util.LruCache
import com.essage.app.EssageApp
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
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import org.json.JSONObject

/** A preview ready to draw: the page's details and its picture on disk, when it has one. */
data class LoadedPreview(val preview: LinkPreview, val image: File?)

/** Whether a card may be fetched by itself for a message, from who sent it. */
enum class LinkTrust {
    /** A saved contact, or the user's own message: the card loads by itself. */
    Auto,

    /** Anyone else: a "tap to load" card, and the page is asked only when it is tapped. */
    Tap,

    /** A blocked sender: no card at all. */
    Never,
}

/** What [LinkPreviews] knows about a message's sender. Blocking: called off the main thread. */
interface LinkSenders {
    suspend fun isSavedContact(address: String): Boolean

    suspend fun isBlocked(address: String): Boolean
}

/** The app's own contacts and block list; nobody is a contact, nobody is blocked, outside the app. */
private class AppLinkSenders(private val context: Context) : LinkSenders {
    private val app get() = context as? EssageApp

    override suspend fun isSavedContact(address: String): Boolean =
        app?.telephony?.repository?.recipient(address)?.displayName != null

    override suspend fun isBlocked(address: String): Boolean = app?.data?.blocking?.isBlocked(address) ?: false
}

/**
 * Fetches link cards (the page's title, a line and its picture) and keeps them in memory and on
 * disk, so a thread opened again shows its cards at once. Only public web pages are fetched:
 * addresses on the phone's own network are never asked, and never over plain http (https is
 * tried instead). A page that has no card is remembered too, and asked again a day later.
 *
 * Fetching a page tells its owner that this phone saw the link, so by default it is done by
 * itself only for saved contacts and the user's own messages ([trust]); for anyone else the card
 * waits to be tapped ([load] with `manual`).
 */
class LinkPreviews(
    context: Context,
    private val setting: () -> LinkPreviewsSetting,
    private val scope: CoroutineScope,
    private val senders: LinkSenders = AppLinkSenders(context.applicationContext),
) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "link_previews")
    private val memory = LruCache<String, Result>(MEMORY_ENTRIES)
    private val flights = HashMap<String, Flight>()
    private val trustCache = LruCache<String, Pair<LinkTrust, Long>>(TRUST_ENTRIES)
    private val network = Semaphore(PARALLEL)
    private val failedAt = ConcurrentHashMap<String, Long>()

    /**
     * A preview, or none (the page has no card). [transient] marks a failure that may pass (offline,
     * timeout, server error): it is not remembered, so the card is tried again later.
     */
    private class Result(val loaded: LoadedPreview?, val transient: Boolean = false)

    /** One fetch of a page, shared by everyone waiting for it, and cancelled when the last one stops. */
    private class Flight {
        lateinit var job: Deferred<Result?>
        var waiters = 0
    }

    /** What is already in memory for [url]: drawn on the first frame without waiting. */
    fun peek(url: String): LoadedPreview? = memory.get(url)?.loaded

    /** The user's choice: whether and where cards may be fetched. */
    fun mode(): LinkPreviewsSetting = setting()

    /** Whether cards may be fetched now (the setting, and Wi-Fi for "Wi-Fi only"). */
    fun enabled(): Boolean = when (setting()) {
        LinkPreviewsSetting.Off -> false
        LinkPreviewsSetting.On -> true
        LinkPreviewsSetting.WifiOnly -> app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false
    }

    /**
     * Whether the card of a message from [address] loads by itself ([outgoing]: the user's own
     * message), waits for a tap, or is not drawn at all (a blocked sender). Answers are kept for a
     * short while, since every bubble of a thread asks.
     */
    suspend fun trust(address: String?, outgoing: Boolean): LinkTrust {
        if (outgoing) return LinkTrust.Auto
        if (address.isNullOrBlank()) return LinkTrust.Tap
        val now = System.currentTimeMillis()
        trustCache.get(address)?.let { (trust, at) -> if (now - at < TRUST_MILLIS) return trust }
        val trust = withContext(Dispatchers.IO) {
            try {
                when {
                    senders.isBlocked(address) -> LinkTrust.Never
                    senders.isSavedContact(address) -> LinkTrust.Auto
                    else -> LinkTrust.Tap
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Could not look up a link's sender", e)
                LinkTrust.Tap
            }
        }
        trustCache.put(address, trust to now)
        return trust
    }

    /**
     * The card for [url] if it is already known (memory or disk), without any network; null when
     * it is not. Lets a card seen before show again for a sender whose cards wait for a tap.
     */
    suspend fun cached(url: String): LoadedPreview? {
        memory.get(url)?.let { return it.loaded }
        return withContext(Dispatchers.IO) {
            readDisk(hash(url), url)?.also { memory.put(url, it) }?.loaded
        }
    }

    /**
     * The card for [url] from memory, disk or the web; null when there is none or fetching is off.
     * [manual] is for a card the user tapped: it asks the page even if the last try failed a
     * moment ago. A fetch shared by several callers is cancelled once none of them waits any more
     * (the bubble scrolled off screen), so a long thread does not queue up pages nobody sees.
     */
    suspend fun load(url: String, manual: Boolean = false): LoadedPreview? {
        memory.get(url)?.let { return it.loaded }
        val flight = synchronized(flights) {
            flights.getOrPut(url) {
                Flight().also { created ->
                    // Lazy, so it cannot finish (and try to remove itself) before it is in the map.
                    created.job = scope.async(Dispatchers.IO, start = CoroutineStart.LAZY) { resolve(url, manual) }
                    created.job.invokeOnCompletion {
                        synchronized(flights) { if (flights[url] === created) flights.remove(url) }
                    }
                }
            }.also { it.waiters++ }
        }
        flight.job.start()
        try {
            return flight.job.await()?.loaded
        } finally {
            synchronized(flights) {
                flight.waiters--
                if (flight.waiters == 0) {
                    if (flights[url] === flight) flights.remove(url)
                    flight.job.cancel()
                }
            }
        }
    }

    private suspend fun resolve(url: String, manual: Boolean): Result? {
        val key = hash(url)
        readDisk(key, url)?.let {
            memory.put(url, it)
            return it
        }
        if (!enabled()) return null
        val failed = failedAt[url]
        if (manual) {
            failedAt.remove(url)
        } else if (failed != null) {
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
        val context = coroutineContext
        val check = { context.ensureActive() }
        try {
            val page = get(url, MAX_PAGE_BYTES, accept = "text/html,application/xhtml+xml", check = check) ?: return@withContext Result(null)
            if (!page.contentType.contains("html")) return@withContext Result(null)
            val head = String(page.bytes, Charsets.ISO_8859_1)
            val charset = page.charset ?: LinkPreviewParser.declaredCharset(head)
            val html = String(page.bytes, charsetOf(charset))
            val preview = LinkPreviewParser.parse(html, page.finalUrl).copy(url = url)
            if (!preview.hasContent) return@withContext Result(null)
            val image = preview.imageUrl?.let { downloadImage(it, key, check) }
            Result(LoadedPreview(preview, image))
        } catch (e: SSLException) {
            // No https to be had (a page that only speaks http is never asked in the clear): final, like a bad page.
            Log.i(TAG, "No preview for a link: ${e.javaClass.simpleName}")
            Result(null)
        } catch (e: IOException) {
            Log.i(TAG, "No preview for a link: ${e.javaClass.simpleName}")
            Result(null, transient = true)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Link preview failed", e)
            Result(null)
        }
    }

    private fun downloadImage(url: String, key: String, check: () -> Unit): File? = try {
        // A picture over the cap is no picture: a cut-off file would not decode.
        val body = get(url, MAX_IMAGE_BYTES, accept = "image/*", allowTruncated = false, check = check)
        if (body == null || !body.contentType.startsWith("image/") || body.bytes.isEmpty()) {
            null
        } else {
            writeAtomically(File(dir, "$key.img"), body.bytes)
        }
    } catch (e: IOException) {
        null
    }

    private class Body(val bytes: ByteArray, val contentType: String, val charset: String?, val finalUrl: String)

    /**
     * GETs [url], following redirects by hand so every hop is checked; null on a refusal. Throws
     * [IOException] when the web could not be reached or answered with a server error, or when it
     * took longer than [TOTAL_MILLIS] in all. A body over [maxBytes] is cut there when
     * [allowTruncated] is set, and refused (null) otherwise. Only https is spoken: an http address
     * (or redirect) is asked over https instead. [check] throws when the caller was cancelled.
     */
    private fun get(url: String, maxBytes: Int, accept: String, allowTruncated: Boolean = true, check: () -> Unit = {}): Body? {
        val deadline = System.nanoTime() + TOTAL_MILLIS * 1_000_000L
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            check()
            if (System.nanoTime() - deadline > 0) throw IOException("Took too long")
            val target = URL(toHttps(current) ?: return null)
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
                val bytes = connection.inputStream.use { readAtMost(it, maxBytes, deadline, allowTruncated, check) } ?: return null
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
            // Used: it goes to the back of the line for the size cap (an hour's grace, to not touch the disk on every scroll).
            if (System.currentTimeMillis() - file.lastModified() > TOUCH_MILLIS) file.setLastModified(System.currentTimeMillis())
            if (empty) return Result(null)
            val image = File(dir, "$key.img").takeIf { json.optBoolean("img") && it.isFile }
            Result(
                LoadedPreview(
                    LinkPreview(
                        url = url,
                        title = json.optString("t").let(LinkPreviewParser::stripBidi).ifEmpty { null },
                        description = json.optString("d").let(LinkPreviewParser::stripBidi).ifEmpty { null },
                        imageUrl = json.optString("i").ifEmpty { null },
                        siteName = json.optString("s").let(LinkPreviewParser::stripBidi).ifEmpty { null },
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
            writeAtomically(File(dir, "$key.json"), json.toString().toByteArray())
            pruneCache(dir, System.currentTimeMillis(), KEEP_MILLIS, MAX_CACHE_BYTES)
        } catch (e: IOException) {
            Log.w(TAG, "Could not save a link preview", e)
        }
    }

    companion object {
        private const val TAG = "LinkPreviews"
        private const val MEMORY_ENTRIES = 200
        private const val TRUST_ENTRIES = 100
        private const val TRUST_MILLIS = 30_000L
        private const val TOUCH_MILLIS = 60L * 60 * 1000
        private const val MAX_CACHE_BYTES = 40L * 1024 * 1024
        /** A file with no partner, or a half-written one, is left alone this long: its writer may be about to finish. */
        private const val SETTLE_MILLIS = 10L * 60 * 1000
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

        /** [url] over https (the port 80 of an http address dropped), or null when it is neither http nor https. */
        internal fun toHttps(url: String): String? {
            val parsed = try {
                URL(url)
            } catch (e: java.net.MalformedURLException) {
                return null
            }
            return when (parsed.protocol) {
                "https" -> url
                "http" -> URL("https", parsed.host, if (parsed.port == 80) -1 else parsed.port, parsed.file + (parsed.ref?.let { "#$it" } ?: "")).toString()
                else -> null
            }
        }

        /** Writes [bytes] to a temporary file and renames it over [file], so a reader never sees half a file. */
        internal fun writeAtomically(file: File, bytes: ByteArray): File {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + TEMP_SUFFIX)
            try {
                temp.writeBytes(bytes)
                if (!temp.renameTo(file)) throw IOException("Could not rename ${temp.name}")
            } catch (e: IOException) {
                temp.delete()
                throw e
            }
            return file
        }

        private const val TEMP_SUFFIX = ".tmp"

        /**
         * Keeps the cache in [dir] small: removes entries (a card's `.json` and its `.img`) older than
         * [keepMillis], leftovers (a picture with no card, a half-written file), and then the least
         * recently used until the rest fits in [maxBytes]. Entries are told by the file's last change,
         * which a use renews. Anything younger than [SETTLE_MILLIS] that looks like a leftover stays: its
         * writer may still be at it.
         */
        internal fun pruneCache(dir: File, now: Long, keepMillis: Long, maxBytes: Long) {
            val files = dir.listFiles() ?: return
            val entries = files.filter { !it.name.endsWith(TEMP_SUFFIX) }.groupBy { it.name.substringBefore('.') }
            for (file in files) {
                if (file.name.endsWith(TEMP_SUFFIX) && now - file.lastModified() > SETTLE_MILLIS) file.delete()
            }
            val live = ArrayList<List<File>>()
            for ((_, group) in entries) {
                val newest = group.maxOf { it.lastModified() }
                val orphan = group.none { it.name.endsWith(".json") }
                if (now - newest > keepMillis || (orphan && now - newest > SETTLE_MILLIS)) {
                    group.forEach { it.delete() }
                } else {
                    live += group
                }
            }
            var total = live.sumOf { group -> group.sumOf { it.length() } }
            if (total <= maxBytes) return
            for (group in live.sortedBy { group -> group.maxOf { it.lastModified() } }) {
                if (total <= maxBytes) break
                total -= group.sumOf { it.length() }
                group.forEach { it.delete() }
            }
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
         * [check] runs before each read and may throw (the caller was cancelled).
         */
        internal fun readAtMost(stream: InputStream, max: Int, deadline: Long, allowTruncated: Boolean, check: () -> Unit = {}): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                check()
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
