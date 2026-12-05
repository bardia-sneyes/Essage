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
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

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
    private var ticker: Job? = null
    private val durations = ConcurrentHashMap<String, Long>()

    override fun toggle(uri: String) {
        val current = state.value
        val media = player
        if (current != null && current.uri == uri && media != null) {
            if (current.playing) {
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
        try {
            next.setDataSource(context, uri.toUri())
            next.setOnCompletionListener {
                state.value = state.value?.copy(playing = false, positionMillis = 0L)
                ticker?.cancel()
            }
            next.prepare()
            next.start()
        } catch (e: IOException) {
            Log.w(TAG, "Can't play $uri", e)
            next.release()
            cantPlay()
            return
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't play $uri", e)
            next.release()
            cantPlay()
            return
        }
        player = next
        val duration = next.duration.toLong().coerceAtLeast(0L)
        durations[uri] = duration
        state.value = AudioPlayback(uri, playing = true, positionMillis = 0L, durationMillis = duration)
        tick()
    }

    private fun cantPlay() {
        Toast.makeText(context, R.string.media_voice_note_cant_play, Toast.LENGTH_SHORT).show()
    }

    override fun seek(uri: String, fraction: Float) {
        val current = state.value ?: return
        val media = player ?: return
        if (current.uri != uri) return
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
        state.value = null
    }

    fun release() = stopPlayer()

    /** Pauses whatever plays, e.g. when recording starts or the app goes to the background. */
    fun pause() {
        val current = state.value ?: return
        if (!current.playing) return
        player?.pause()
        ticker?.cancel()
        state.value = current.copy(playing = false, positionMillis = player?.currentPosition?.toLong() ?: current.positionMillis)
    }

    override suspend fun readText(uri: String): String? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri.toUri())?.use { stream ->
                val buffer = ByteArray(MAX_TEXT_BYTES)
                var read = 0
                while (read < buffer.size) {
                    val n = stream.read(buffer, read, buffer.size - read)
                    if (n < 0) break
                    read += n
                }
                String(buffer, 0, read, Charsets.UTF_8)
            }
        } catch (e: IOException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    override suspend fun sizeOf(uri: String): Long? = CaptureFiles.sizeOf(context, uri.toUri())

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
        const val MAX_TEXT_BYTES = 64 * 1024
    }
}
