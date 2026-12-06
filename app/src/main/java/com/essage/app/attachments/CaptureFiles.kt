package com.essage.app.attachments

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Files the composer makes itself: camera shots, voice notes and contact cards. They live in
 * cache/captures (exposed through the app's FileProvider, `<applicationId>.files`, so the camera
 * app can write into them) until they are a day old; the MMS copies what it sends into its PDU.
 */
object CaptureFiles {
    private const val DIR = "captures"
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private const val PRUNE_EVERY_MS = 10 * 60 * 1000L

    /** A new empty file named [name] in its own folder. Old files are cleared by [prune], off the UI thread. */
    fun newFile(context: Context, name: String): File {
        val root = File(context.cacheDir, DIR)
        val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        return File(dir, name)
    }

    fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, context.packageName + ".files", file)

    /** A content:// URI the camera may write a photo (or video) into. */
    fun newCaptureUri(context: Context, video: Boolean): Uri {
        val stamp = System.currentTimeMillis()
        val file = newFile(context, if (video) "VID_$stamp.mp4" else "IMG_$stamp.jpg")
        return uriFor(context, file)
    }

    /** Writes [card] as a .vcf file and returns its URI. */
    suspend fun writeVCard(context: Context, card: ContactCard): Uri = withContext(Dispatchers.IO) {
        val file = newFile(context, VCard.fileName(card))
        file.writeText(VCard.build(card), Charsets.UTF_8)
        uriFor(context, file)
    }

    /** Size and display name of any content URI, as far as its provider tells. */
    suspend fun describe(context: Context, uri: Uri): Pair<Long?, String?> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE, OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (!c.moveToFirst()) return@use null to null
                    val size = if (c.isNull(0)) null else c.getLong(0).takeIf { it >= 0 }
                    val name = if (c.isNull(1)) null else c.getString(1)
                    size to name
                } ?: (null to null)
        } catch (e: RuntimeException) {
            null to null
        }
    }

    /** Size of a file behind [uri], also when the provider has no SIZE column. */
    suspend fun sizeOf(context: Context, uri: Uri): Long? {
        describe(context, uri).first?.let { return it }
        return withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length.takeIf { size -> size >= 0 } }
            } catch (e: Exception) {
                null
            }
        }
    }

    /** Deletes captures older than a day, at most once every few minutes. */
    suspend fun prune(context: Context) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (now - lastPrune < PRUNE_EVERY_MS) return@withContext
        lastPrune = now
        val cutoff = now - MAX_AGE_MS
        File(context.cacheDir, DIR).listFiles()?.forEach { if (it.lastModified() < cutoff) it.deleteRecursively() }
    }

    @Volatile
    private var lastPrune = 0L
}
