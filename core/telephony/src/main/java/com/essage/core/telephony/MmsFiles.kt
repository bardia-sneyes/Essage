package com.essage.core.telephony

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID

/** Serves the PDU files in cache/mms/ to the system MMS service. */
// Public: the manifest instantiates it by name.
class MmsFileProvider : FileProvider(R.xml.essage_mms_paths)

/** Scratch files for PDUs on their way to or from the system MMS service. */
internal object MmsFiles {

    /** Packages that host the MMS service on AOSP and on Samsung builds. */
    private val mmsServicePackages = listOf("com.android.phone", "com.android.mms.service")

    fun newFile(context: Context, prefix: String): File {
        val dir = File(context.cacheDir, "mms").apply { mkdirs() }
        return File(dir, "$prefix-${UUID.randomUUID()}.pdu")
    }

    fun uriFor(context: Context, file: File): Uri {
        val uri = FileProvider.getUriForFile(context, authority(context), file)
        // The framework grants access on our behalf too; this covers builds where it doesn't.
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        mmsServicePackages.forEach { pkg ->
            try {
                context.grantUriPermission(pkg, uri, flags)
            } catch (e: RuntimeException) {
                Log.d(TAG, "No grant for $pkg", e)
            }
        }
        return uri
    }

    /** Drops the grants and the file once the MMS service is done with it. */
    fun release(context: Context, file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, authority(context), file)
            context.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        } catch (e: RuntimeException) {
            Log.d(TAG, "Revoke failed", e)
        }
        file.delete()
    }

    /** Returns the path for a result intent, or null if the file is not ours. */
    fun fileFromPath(context: Context, path: String?): File? {
        val file = File(path ?: return null)
        val dir = File(context.cacheDir, "mms").canonicalFile
        return file.takeIf { it.canonicalFile.parentFile == dir }
    }

    /** Deletes leftovers older than a day (results that never came back). */
    fun prune(context: Context) {
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        File(context.cacheDir, "mms").listFiles()?.forEach { if (it.lastModified() < cutoff) it.delete() }
    }

    private fun authority(context: Context) = "${context.packageName}.mmsfiles"
}
