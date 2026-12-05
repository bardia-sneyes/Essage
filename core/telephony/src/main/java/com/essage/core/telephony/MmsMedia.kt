package com.essage.core.telephony

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.telephony.SmsManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Thrown when an attachment can't be made small enough for the carrier. */
class AttachmentTooLargeException(message: String) : IOException(message)

/** Carrier MMS limits, from the carrier config with conservative fallbacks. */
internal data class MmsLimits(
    val maxMessageBytes: Int,
    val maxImageWidth: Int,
    val maxImageHeight: Int,
    /** Some MMSCs reject parts carrying a Content-Disposition header. */
    val contentDisposition: Boolean = true,
) {
    companion object {
        fun forSubscription(context: Context, subscriptionId: Int): MmsLimits {
            val config: Bundle? = try {
                smsManagerFor(context, subscriptionId).carrierConfigValues
            } catch (e: RuntimeException) {
                null
            }
            fun int(key: String, fallback: Int) = config?.getInt(key, fallback)?.takeIf { it > 0 } ?: fallback
            return MmsLimits(
                maxMessageBytes = int(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, 300 * 1024),
                maxImageWidth = int(SmsManager.MMS_CONFIG_MAX_IMAGE_WIDTH, 1600),
                maxImageHeight = int(SmsManager.MMS_CONFIG_MAX_IMAGE_HEIGHT, 1600),
                contentDisposition = config?.getBoolean(SmsManager.MMS_CONFIG_SUPPORT_MMS_CONTENT_DISPOSITION, true) ?: true,
            )
        }
    }
}

/** Reading attachments and shrinking pictures to fit an MMS. */
internal object MmsMedia {

    /** Room left for headers, SMIL and text inside the carrier limit. */
    private const val OVERHEAD_BYTES = 8 * 1024
    private val qualities = intArrayOf(90, 80, 70, 60, 50, 40)

    fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (e: RuntimeException) {
        null
    }

    /** Reads the whole file, or throws [AttachmentTooLargeException] once it passes [maxBytes]. */
    fun readBytes(context: Context, uri: Uri, maxBytes: Int): ByteArray =
        readCapped(context, uri, maxBytes) ?: throw AttachmentTooLargeException("This file is too large to send by MMS")

    /** Like [readBytes] but null when the file is bigger than [maxBytes]. */
    private fun readCapped(context: Context, uri: Uri, maxBytes: Int): ByteArray? {
        // Opened separately: a null from the cap must not be mistaken for a file that won't open.
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
        return input.use { readCapped(it, maxBytes) }
    }

    /**
     * Reads [input] up to [maxBytes]; null as soon as it is longer. The size of a shared file is
     * often unknown up front, and reading all of a huge one would run out of memory.
     */
    fun readCapped(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > maxBytes) return null
            out.write(buffer, 0, read)
        }
    }

    /** Byte budget for each of [count] attachments. */
    fun budgetPerAttachment(limits: MmsLimits, textBytes: Int, count: Int): Int =
        ((limits.maxMessageBytes - OVERHEAD_BYTES - textBytes) / count.coerceAtLeast(1)).coerceAtLeast(16 * 1024)

    /**
     * Returns the picture as-is when it already fits, otherwise re-encoded as a JPEG scaled
     * to the carrier's size limits and squeezed until it is under [budget] bytes.
     * GIFs are kept as they are (re-encoding would drop the animation) when they fit.
     */
    fun fitImage(context: Context, uri: Uri, contentType: String, budget: Int, limits: MmsLimits): Pair<ByteArray, String> {
        // Only a picture already under the budget can be sent as-is, so never read more than that;
        // a bigger one is decoded straight from the Uri.
        val original = readCapped(context, uri, budget)
        if (original != null) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(original, 0, original.size, bounds)
            val fitsDimensions = bounds.outWidth in 1..limits.maxImageWidth && bounds.outHeight in 1..limits.maxImageHeight
            // HEIC/WebP etc. are re-encoded: many recipients' MMS clients can't show them.
            val portable = contentType in setOf("image/jpeg", "image/jpg", "image/png", "image/gif")
            if (portable && (fitsDimensions || contentType == "image/gif")) return original to contentType
        }
        try {
            val bitmap = decodeUpright(context, uri)
                ?: throw AttachmentTooLargeException("Can't read this picture")
            var scale = minOf(1f, limits.maxImageWidth / bitmap.width.toFloat(), limits.maxImageHeight / bitmap.height.toFloat())
            repeat(6) {
                val scaled = flattenOnWhite(scaleBitmap(bitmap, scale))
                for (quality in qualities) {
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    if (out.size() <= budget) return out.toByteArray() to "image/jpeg"
                }
                scale *= 0.7f
            }
        } catch (e: OutOfMemoryError) {
            throw AttachmentTooLargeException("This picture is too large to process")
        }
        throw AttachmentTooLargeException("This picture is too large to send by MMS")
    }

    /** JPEG has no alpha, so transparent pixels would turn black; put the picture on white. */
    private fun flattenOnWhite(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, null)
        }
        return flat
    }

    /** Decodes with EXIF rotation applied, so the recipient sees it the right way up. */
    private fun decodeUpright(context: Context, uri: Uri): Bitmap? = try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            // Avoid decoding a 50 MP photo at full size just to shrink it.
            if (longest > 4096) {
                val factor = 4096f / longest
                decoder.setTargetSize(
                    (info.size.width * factor).roundToInt().coerceAtLeast(1),
                    (info.size.height * factor).roundToInt().coerceAtLeast(1),
                )
            }
        }
    } catch (e: IOException) {
        decodeStream(context, uri)
    } catch (e: RuntimeException) {
        decodeStream(context, uri)
    }

    private fun decodeStream(context: Context, uri: Uri): Bitmap? =
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }

    private fun scaleBitmap(bitmap: Bitmap, scale: Float): Bitmap {
        if (scale >= 1f) return bitmap
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }
}
