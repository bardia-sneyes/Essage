package com.essage.app.brands

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache

/** Decoded logos, kept in memory while they are on screen. Logos are small squares (288 px). */
object BrandLogos {
    private const val TAG = "BrandLogos"
    private const val MAX_SIDE = 1_024
    private const val CACHE_BYTES = 16 * 1024 * 1024

    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** The logo if it is in memory already; never touches the disk. */
    fun cached(path: String): Bitmap? = cache.get(path)

    /** The logo at [path], or null when it can't be read. Blocking: call off the main thread. */
    fun load(path: String): Bitmap? {
        cached(path)?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth !in 1..MAX_SIDE || bounds.outHeight !in 1..MAX_SIDE) {
            Log.w(TAG, "Can't read the logo $path (${bounds.outWidth}x${bounds.outHeight})")
            return null
        }
        val bitmap = BitmapFactory.decodeFile(path) ?: return null
        // Drawn from 32 dp up to 96 dp: the smaller sizes stay smooth.
        bitmap.setHasMipMap(true)
        cache.put(path, bitmap)
        return bitmap
    }
}
