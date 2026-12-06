package com.essage.app.attachments

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContract
import com.essage.core.telephony.AttachmentRules

/**
 * How much video still fits the message: the camera is told to stop at [sizeBytes] or
 * [durationSeconds], so a clip never ends up too large for MMS after the fact. Nothing is
 * transcoded; the clip is sent as recorded.
 */
internal data class VideoLimit(val sizeBytes: Long, val durationSeconds: Int) {
    companion object {
        /** Share of the free room held back, because camera apps stop a little after the size limit. */
        private const val HEADROOM_DIVISOR = 10

        /** Smaller than this is not a clip worth recording. */
        private const val MIN_SIZE_BYTES = 24 * 1024L

        /** Low-quality camera output (about 256 kbit/s with sound), used to turn room into seconds. */
        private const val BYTES_PER_SECOND = 32 * 1024L

        private const val MAX_SECONDS = 60

        /**
         * What fits next to the [attachedBytes] already in a message limited to [maxMessageBytes];
         * null when there is no room for even a short clip.
         */
        fun forRoom(maxMessageBytes: Long, attachedBytes: Long): VideoLimit? {
            val free = maxMessageBytes - AttachmentRules.OVERHEAD_BYTES - attachedBytes
            val size = free - free / HEADROOM_DIVISOR
            if (size < MIN_SIZE_BYTES) return null
            return VideoLimit(size, (size / BYTES_PER_SECOND).toInt().coerceIn(1, MAX_SECONDS))
        }
    }
}

/**
 * Like [androidx.activity.result.contract.ActivityResultContracts.CaptureVideo], but asks the
 * camera for the lowest quality and a size and duration limit (see [VideoLimit]).
 */
internal class CaptureLimitedVideo : ActivityResultContract<CaptureLimitedVideo.Request, Boolean>() {

    class Request(val output: Uri, val limit: VideoLimit)

    override fun createIntent(context: Context, input: Request): Intent =
        Intent(MediaStore.ACTION_VIDEO_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, input.output)
            .putExtra(MediaStore.EXTRA_SIZE_LIMIT, input.limit.sizeBytes)
            .putExtra(MediaStore.EXTRA_DURATION_LIMIT, input.limit.durationSeconds)
            .putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            .apply { clipData = ClipData.newRawUri("", input.output) }

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = resultCode == Activity.RESULT_OK
}
