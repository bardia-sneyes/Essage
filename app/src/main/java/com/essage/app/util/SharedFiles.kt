package com.essage.app.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.essage.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Hands copies of our private files (MMS parts) to other apps. Authority: <applicationId>.files */
class ShareFileProvider : FileProvider(R.xml.shared_files)

/**
 * content://mms/part URIs are readable only by the default SMS app, so opening or sharing an
 * attachment means copying it into the cache first and exposing the copy via [ShareFileProvider].
 */
object SharedFiles {
    private const val DIR = "shared"
    private const val MAX_AGE_MS = 60 * 60 * 1000L

    private val UNSAFE_NAME_CHARS = Regex("[^A-Za-z0-9._-]")

    /** Types another app may be asked to open; anything else is only offered through Share. */
    private val openableTypes = setOf(
        "application/pdf",
        "text/plain",
        "text/x-vcard",
        "text/vcard",
        "text/x-vcalendar",
        "text/calendar",
    )

    private val extensions = mapOf(
        "image/jpeg" to "jpg",
        "image/jpg" to "jpg",
        "image/png" to "png",
        "image/gif" to "gif",
        "image/webp" to "webp",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "image/bmp" to "bmp",
        "video/mp4" to "mp4",
        "video/3gpp" to "3gp",
        "video/3gpp2" to "3g2",
        "video/webm" to "webm",
        "audio/amr" to "amr",
        "audio/mpeg" to "mp3",
        "audio/mp4" to "m4a",
        "audio/aac" to "aac",
        "audio/ogg" to "ogg",
        "audio/3gpp" to "3gp",
        "text/x-vcard" to "vcf",
        "text/vcard" to "vcf",
        "text/x-vcalendar" to "vcs",
        "application/pdf" to "pdf",
        "text/csv" to "csv",
    )

    /** Copies [source] into the cache and returns a content:// URI other apps may be granted. */
    suspend fun export(context: Context, source: Uri, contentType: String, name: String?): Uri =
        withContext(Dispatchers.IO) {
            val root = File(context.cacheDir, DIR)
            prune(root)
            // A fresh folder per copy keeps the original file name without collisions.
            val dir = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
            val file = File(dir, fileName(name, contentType))
            val input = context.contentResolver.openInputStream(source)
                ?: throw IOException("Can't read this attachment")
            input.use { stream -> file.outputStream().use { stream.copyTo(it) } }
            FileProvider.getUriForFile(context, authority(context), file)
        }

    /** Writes [text] to a file of its own and returns a content:// URI other apps may be granted. */
    suspend fun write(context: Context, text: String, contentType: String, name: String): Uri = withContext(Dispatchers.IO) {
        val root = File(context.cacheDir, DIR)
        prune(root)
        val file = File(File(root, UUID.randomUUID().toString()).apply { mkdirs() }, fileName(name, contentType))
        file.writeText(text)
        FileProvider.getUriForFile(context, authority(context), file)
    }

    /** [contentType] in lower case and without parameters ("text/x-vcard; charset=utf-8" is "text/x-vcard"). */
    fun baseType(contentType: String): String = contentType.substringBefore(';').trim().lowercase()

    /**
     * Whether Open (rather than Share) is offered for a part of this type: pictures, video, audio,
     * PDFs, plain text, contact cards and calendar entries. Anything else (web pages, scripts,
     * archives, installers, vector images that can carry scripts) could be run by the viewer that
     * picks it up, so it is only handed over through Share.
     */
    fun canOpenExternally(contentType: String): Boolean {
        val type = baseType(contentType)
        return type in openableTypes ||
            (type.startsWith("image/") && type != "image/svg+xml") ||
            type.startsWith("video/") ||
            type.startsWith("audio/")
    }

    fun viewIntent(uri: Uri, contentType: String): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, baseType(contentType))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    fun shareIntent(uri: Uri, contentType: String): Intent {
        val send = Intent(Intent.ACTION_SEND)
            .setType(baseType(contentType).ifEmpty { "*/*" })
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        return Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** A safe file name that keeps [name] when there is one and always ends in a fitting extension. */
    fun fileName(name: String?, contentType: String): String {
        val cleaned = name
            ?.substringAfterLast('/')
            ?.replace(UNSAFE_NAME_CHARS, "_")
            ?.trim('.', '_')
            ?.takeIf { it.isNotEmpty() }
            ?.take(80)
        val ext = extensions[baseType(contentType)]
        val base = cleaned ?: "attachment"
        return when {
            ext == null -> base
            base.endsWith(".$ext", ignoreCase = true) -> base
            // Carriers often name parts "image.jpeg" or "IMG_1"; keep a known extension if present.
            cleaned != null && cleaned.substringAfterLast('.', "").length in 2..4 -> base
            else -> "$base.$ext"
        }
    }

    private fun authority(context: Context) = context.packageName + ".files"

    private fun prune(root: File) {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        root.listFiles()?.forEach { if (it.lastModified() < cutoff) it.deleteRecursively() }
    }
}
