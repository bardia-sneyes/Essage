package com.essage.app.brands

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.ZipInputStream
import org.json.JSONException
import org.json.JSONObject

/** The list on GitHub isn't one Essage can trust or read; nothing of it is used. */
class BadBrandPackException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What the newest list says about itself, signed by Essage's key. */
data class BrandManifest(
    /** Goes up with every list. An older one is never taken, so a removed number can't be brought back. */
    val version: Int,
    val size: Long,
    val sha256: String,
) {
    companion object {
        private const val FORMAT = 1
        private const val MAX_ZIP_BYTES = 32L * 1024 * 1024

        /** The public half of the key the lists are signed with; the private half is not in any repository. */
        const val PUBLIC_KEY =
            "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE2wQkP0GT8+NuI0FpobBFgbeNNwUdA0QOSiGFA1Dml2tV/GIcwshChDCnemFPSUwM1eNm9y7JMsgp6jyuqAkdlA=="

        /**
         * Opens [envelope], `{"signed": "<json>", "signature": "<base64>"}`. The signature (ECDSA
         * P-256 over SHA-256) is checked before anything in the signed text is read.
         */
        fun open(envelope: String, publicKey: String = PUBLIC_KEY): BrandManifest {
            try {
                val root = JSONObject(envelope)
                val signed = root.getString("signed")
                if (!genuine(signed, root.getString("signature"), publicKey)) throw BadBrandPackException("Wrong signature")
                val o = JSONObject(signed)
                if (o.getInt("format") != FORMAT) throw BadBrandPackException("Unknown format ${o.getInt("format")}")
                val manifest = BrandManifest(o.getInt("version"), o.getLong("size"), o.getString("sha256").lowercase())
                if (manifest.version <= 0 || manifest.size !in 1..MAX_ZIP_BYTES || !SHA256.matches(manifest.sha256)) throw BadBrandPackException("Bad manifest $manifest")
                return manifest
            } catch (e: JSONException) {
                throw BadBrandPackException("Unreadable manifest", e)
            }
        }

        private fun genuine(text: String, signature: String, publicKey: String): Boolean = try {
            val key: PublicKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKey)))
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(text.toByteArray())
                verify(Base64.getDecoder().decode(signature))
            }
        } catch (e: GeneralSecurityException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }

        private val SHA256 = Regex("[0-9a-f]{64}")
    }
}

/** Unpacks a list whose checksum already matched its manifest. */
object BrandZip {
    private val LOGO = Regex("logos/[a-z0-9][a-z0-9-]{0,63}\\.webp")
    private const val MAX_LIST_BYTES = 4 * 1024 * 1024
    private const val MAX_LOGO_BYTES = 256 * 1024
    private const val MAX_ENTRIES = 5_000
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    /**
     * Writes [zip] into [dir]: the list and its logos, nothing else. A name that isn't exactly one
     * of those (a path out of [dir], say) or a file larger than it should be refuses the whole zip.
     */
    fun unpack(zip: File, dir: File) {
        File(dir, BrandPack.LOGOS).mkdirs()
        var entries = 0
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (entry.isDirectory) continue
                if (++entries > MAX_ENTRIES) throw BadBrandPackException("Too many files")
                val max = when {
                    entry.name == BrandPack.FILE -> MAX_LIST_BYTES
                    LOGO.matches(entry.name) -> MAX_LOGO_BYTES
                    else -> throw BadBrandPackException("Unexpected file ${entry.name}")
                }
                val bytes = input.readAtMost(max) ?: throw BadBrandPackException("${entry.name} is too large")
                total += bytes.size
                if (total > MAX_TOTAL_BYTES) throw BadBrandPackException("Too large")
                File(dir, entry.name).writeBytes(bytes)
            }
        }
        if (!File(dir, BrandPack.FILE).isFile) throw BadBrandPackException("No list inside")
    }

    /** The rest of this entry, or null when it holds more than [max] bytes. */
    @Throws(IOException::class)
    private fun InputStream.readAtMost(max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val read = read(buffer)
            if (read < 0) return out.toByteArray()
            if (out.size() + read > max) return null
            out.write(buffer, 0, read)
        }
    }
}
