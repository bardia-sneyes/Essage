package com.essage.app.attachments

import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.widget.Toast
import androidx.core.net.toUri
import com.essage.app.R
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/** The one voice note playing (or paused) in a conversation. */
data class AudioPlayback(
    val uri: String,
    val playing: Boolean,
    val positionMillis: Long,
    val durationMillis: Long,
) {
    val progress: Float get() = if (durationMillis > 0) (positionMillis.toFloat() / durationMillis).coerceIn(0f, 1f) else 0f
}

/**
 * What the bubbles need to show audio, contact and file parts: reading small parts, sizes and
 * durations, and playing one voice note at a time. [AndroidAttachmentMedia] in the app, a fake in
 * screenshot tests; provided through [LocalAttachmentMedia].
 */
interface AttachmentMedia {
    val playback: State<AudioPlayback?>

    fun toggle(uri: String)

    fun seek(uri: String, fraction: Float)

    /** Text of a small part (a contact card), or null. */
    suspend fun readText(uri: String): String?

    /** The contact card in a vCard part, or null when it can't be read or has none. */
    suspend fun contactCard(uri: String): ContactCard? = readText(uri)?.let(VCard::parse)

    suspend fun sizeOf(uri: String): Long?

    suspend fun durationOf(uri: String): Long?
}

/** Nothing plays and nothing loads; the bubbles still draw from the part's type and name. */
object NoAttachmentMedia : AttachmentMedia {
    override val playback: State<AudioPlayback?> = mutableStateOf(null)
    override fun toggle(uri: String) = Unit
    override fun seek(uri: String, fraction: Float) = Unit
    override suspend fun readText(uri: String): String? = null
    override suspend fun sizeOf(uri: String): Long? = null
    override suspend fun durationOf(uri: String): Long? = null
}

val LocalAttachmentMedia = staticCompositionLocalOf<AttachmentMedia> { NoAttachmentMedia }

/** [AttachmentMedia] on the content resolver and [MediaPlayer]. Call [release] when the screen goes. */
class AndroidAttachmentMedia(
    private val context: Context,
    private val scope: CoroutineScope,
) : AttachmentMedia {

    private val state = mutableStateOf<AudioPlayback?>(null)
    override val playback: State<AudioPlayback?> = state

    private var player: MediaPlayer? = null

    /** Whether [player] has finished preparing (it opens and decodes off the UI thread). */
    private var prepared = false
    private var ticker: Job? = null

    // Parts are read again each time a bubble scrolls back into view; remember what was found.
    private val durations = SmallLru<String, Long>(CACHE_SIZE)
    private val sizes = SmallLru<String, Long>(CACHE_SIZE)
    private val cards = SmallLru<String, ContactCard>(CACHE_SIZE)

    override fun toggle(uri: String) {
        val current = state.value
        val media = player
        if (current != null && current.uri == uri && media != null) {
            if (!prepared) {
                // Tapped again while it was still loading: cancel.
                stopPlayer()
            } else if (current.playing) {
                media.pause()
                state.value = current.copy(playing = false, positionMillis = media.currentPosition.toLong())
            } else {
                media.start()
                state.value = current.copy(playing = true)
                tick()
            }
            return
        }
        stopPlayer()
        val next = MediaPlayer()
        player = next
        state.value = AudioPlayback(uri, playing = true, positionMillis = 0L, durationMillis = durations[uri] ?: 0L)
        scope.launch {
            // Opening a content URI is I/O, and decoding takes a moment: neither on the UI thread.
            val opened = withContext(Dispatchers.IO) {
                try {
                    next.setDataSource(context, uri.toUri())
                    true
                } catch (e: IOException) {
                    Log.w(TAG, "Can't play $uri", e)
                    false
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Can't play $uri", e)
                    false
                }
            }
            if (player !== next) return@launch // stopped or replaced while opening; stopPlayer released it
            if (!opened) {
                failed()
                return@launch
            }
            next.setOnCompletionListener {
                state.value = state.value?.copy(playing = false, positionMillis = 0L)
                ticker?.cancel()
            }
            next.setOnErrorListener { _, _, _ ->
                if (player === next) failed()
                true
            }
            next.setOnPreparedListener { ready ->
                if (player !== ready) return@setOnPreparedListener
                val duration = ready.duration.toLong().coerceAtLeast(0L)
                durations[uri] = duration
                ready.start()
                prepared = true
                state.value = AudioPlayback(uri, playing = true, positionMillis = 0L, durationMillis = duration)
                tick()
            }
            try {
                next.prepareAsync()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Can't play $uri", e)
                failed()
            }
        }
    }

    private fun failed() {
        stopPlayer()
        cantPlay()
    }

    private fun cantPlay() {
        Toast.makeText(context, R.string.media_voice_note_cant_play, Toast.LENGTH_SHORT).show()
    }

    override fun seek(uri: String, fraction: Float) {
        val current = state.value ?: return
        val media = player ?: return
        if (current.uri != uri || !prepared) return
        val position = (current.durationMillis * fraction.coerceIn(0f, 1f)).toLong()
        media.seekTo(position.toInt())
        state.value = current.copy(positionMillis = position)
    }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val media = player ?: break
                val current = state.value ?: break
                if (!current.playing) break
                state.value = current.copy(positionMillis = media.currentPosition.toLong())
                delay(TICK_MS)
            }
        }
    }

    private fun stopPlayer() {
        ticker?.cancel()
        player?.release()
        player = null
        prepared = false
        state.value = null
    }

    fun release() = stopPlayer()

    /** Pauses whatever plays, e.g. when recording starts or the app goes to the background. */
    fun pause() {
        val current = state.value ?: return
        if (!current.playing) return
        if (!prepared) {
            stopPlayer()
            return
        }
        player?.pause()
        ticker?.cancel()
        state.value = current.copy(playing = false, positionMillis = player?.currentPosition?.toLong() ?: current.positionMillis)
    }

    override suspend fun readText(uri: String): String? = readBytes(uri)?.let { String(it, Charsets.UTF_8) }

    override suspend fun contactCard(uri: String): ContactCard? {
        cards[uri]?.let { return it }
        return readBytes(uri)?.let(VCard::parse)?.also { cards[uri] = it }
    }

    /** Up to [MAX_TEXT_BYTES] of the part; a card with a photo can be a few hundred KB. */
    private suspend fun readBytes(uri: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri.toUri())?.use { stream ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                while (out.size() < MAX_TEXT_BYTES) {
                    val n = stream.read(buffer, 0, minOf(buffer.size, MAX_TEXT_BYTES - out.size()))
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    override suspend fun sizeOf(uri: String): Long? {
        sizes[uri]?.let { return it }
        return CaptureFiles.sizeOf(context, uri.toUri())?.also { sizes[uri] = it }
    }

    override suspend fun durationOf(uri: String): Long? {
        durations[uri]?.let { return it }
        return withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri.toUri())
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } catch (e: RuntimeException) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }?.also { durations[uri] = it }
    }

    private companion object {
        const val TAG = "AttachmentMedia"
        const val TICK_MS = 100L
        const val MAX_TEXT_BYTES = 1024 * 1024
        const val CACHE_SIZE = 256
    }
}
