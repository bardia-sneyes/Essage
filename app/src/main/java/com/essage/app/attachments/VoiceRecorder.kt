package com.essage.app.attachments

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import kotlin.math.sqrt

/** What the composer shows while a voice note is being recorded. */
data class VoiceRecording(
    val elapsedMillis: Long,
    /** Recent input levels, 0..1, oldest first: the live waveform. */
    val levels: List<Float>,
    /** Started from the attachment sheet: no finger on the mic, so Cancel and Done are buttons. */
    val locked: Boolean = false,
)

/** A finished voice note. */
data class VoiceNote(val file: File, val durationMillis: Long) {
    companion object {
        const val MIME = "audio/amr"
    }
}

/**
 * Records voice notes as AMR-NB (audio/amr): 8 kHz speech at 12.2 kbit/s, about 1.6 KB a second,
 * which every carrier and MMS client plays and which fits minutes into a 300 KB message.
 */
class VoiceRecorder(private val context: Context) {

    private val _state = MutableStateFlow<VoiceRecording?>(null)
    val state: StateFlow<VoiceRecording?> = _state.asStateFlow()

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L
    private var ticker: Job? = null

    val isRecording: Boolean get() = recorder != null

    /**
     * Starts recording (RECORD_AUDIO must be granted). It stops by itself after [maxSeconds],
     * calling [onLimit] with the note. Returns false when the microphone can't be opened.
     */
    fun start(scope: CoroutineScope, maxSeconds: Int, locked: Boolean = false, onLimit: (VoiceNote?) -> Unit = {}): Boolean {
        if (recorder != null) return true
        val target = CaptureFiles.newFile(context, "Voice_${System.currentTimeMillis()}.amr")
        val media = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            media.setAudioSource(MediaRecorder.AudioSource.MIC)
            media.setOutputFormat(MediaRecorder.OutputFormat.AMR_NB)
            media.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB)
            media.setAudioSamplingRate(8_000)
            media.setAudioEncodingBitRate(12_200)
            media.setMaxDuration(maxSeconds.coerceAtLeast(1) * 1000)
            media.setOutputFile(target.absolutePath)
            media.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED) onLimit(stop())
            }
            media.prepare()
            media.start()
        } catch (e: IOException) {
            Log.w(TAG, "Could not start recording", e)
            media.release()
            target.delete()
            return false
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not start recording", e)
            media.release()
            target.delete()
            return false
        }
        recorder = media
        file = target
        startedAt = System.currentTimeMillis()
        _state.value = VoiceRecording(0L, emptyList(), locked)
        ticker = scope.launch {
            while (isActive) {
                val level = try {
                    recorder?.maxAmplitude ?: 0
                } catch (e: IllegalStateException) {
                    0
                }
                val current = _state.value ?: break
                _state.value = current.copy(
                    elapsedMillis = System.currentTimeMillis() - startedAt,
                    levels = (current.levels + normalise(level)).takeLast(MAX_LEVELS),
                )
                delay(TICK_MS)
            }
        }
        return true
    }

    /** Switches a held recording to hands-free (no effect on the audio). */
    fun lock() {
        _state.value = _state.value?.copy(locked = true)
    }

    /** Stops and keeps the note; null when it was too short to be meant or failed. */
    fun stop(): VoiceNote? {
        val media = recorder ?: return null
        val target = file
        val duration = System.currentTimeMillis() - startedAt
        val ok = try {
            media.stop()
            true
        } catch (e: RuntimeException) {
            // stop() throws when nothing was recorded yet.
            false
        }
        release(media)
        if (!ok || target == null || duration < MIN_MILLIS || target.length() == 0L) {
            target?.delete()
            return null
        }
        return VoiceNote(target, duration)
    }

    /** Stops and throws the recording away. */
    fun cancel() {
        val media = recorder ?: return
        // release() clears [file], so keep the reference to delete the raw recording.
        val target = file
        try {
            media.stop()
        } catch (e: RuntimeException) {
            // Nothing recorded yet.
        }
        release(media)
        target?.delete()
    }

    private fun release(media: MediaRecorder) {
        ticker?.cancel()
        ticker = null
        media.release()
        recorder = null
        file = null
        _state.value = null
    }

    companion object {
        private const val TAG = "VoiceRecorder"
        private const val TICK_MS = 70L
        const val MAX_LEVELS = 36
        const val MIN_MILLIS = 600L

        /** maxAmplitude 0..32767 to 0..1, with a square root so speech doesn't hug the floor. */
        fun normalise(amplitude: Int): Float = sqrt(amplitude.coerceIn(0, 32_767) / 32_767f).coerceIn(0f, 1f)
    }
}
