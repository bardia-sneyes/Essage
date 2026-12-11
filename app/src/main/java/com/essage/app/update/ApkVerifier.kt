package com.essage.app.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest

/** Whether this copy of Essage can take updates from GitHub. */
enum class UpdateSupport {
    Supported,

    /** A debug or preview build (com.essage.debug): a release APK is a different app to Android. */
    TestBuild,

    /** com.essage, but not signed with the release key (built by someone else): Android would refuse the update. */
    OtherKey,
}

/** Who Essage's releases are from, and the checks a downloaded APK must pass before it is installed. */
object ApkVerifier {
    const val PACKAGE = "com.essage"

    /** SHA-256 of the certificate every Essage release is signed with (apksigner verify --print-certs). */
    const val RELEASE_CERT_SHA256 = "5813b63f701366615e23db39567f113e39dac3de33e71d2534bf128d2bf7aa78"

    /** What an installed app or an APK file says about itself. */
    data class Identity(val packageName: String, val versionCode: Long, val certSha256: List<String>)

    fun support(installed: Identity): UpdateSupport = when {
        installed.packageName != PACKAGE -> UpdateSupport.TestBuild
        installed.certSha256 != listOf(RELEASE_CERT_SHA256) -> UpdateSupport.OtherKey
        else -> UpdateSupport.Supported
    }

    /**
     * Whether [apk] may replace [installed]: the same package, exactly the [expectedVersionCode] the
     * release named and newer than what's installed, and signed by the release key alone, the very
     * key the installed app is signed with. Android checks the signature again when it installs.
     */
    fun mayReplace(apk: Identity, installed: Identity, expectedVersionCode: Long): Boolean =
        apk.packageName == PACKAGE &&
            installed.packageName == PACKAGE &&
            apk.versionCode == expectedVersionCode &&
            apk.versionCode > installed.versionCode &&
            apk.certSha256 == listOf(RELEASE_CERT_SHA256) &&
            installed.certSha256 == apk.certSha256

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    /** This app as Android has it installed. */
    fun installed(context: Context): Identity {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        return identity(info) ?: Identity(context.packageName, PackageInfoCompat.getLongVersionCode(info), emptyList())
    }

    /** What the APK at [file] says it is, or null when Android can't read it as an app. */
    fun archive(context: Context, file: File): Identity? {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
        } ?: return null
        return identity(info)
    }

    /** Null when the signing information is missing, so nothing unsigned passes for signed. */
    private fun identity(info: PackageInfo): Identity? {
        val signing = info.signingInfo ?: return null
        // The certificates the APK is signed with now, not the ones it rotated away from.
        val signers: Array<Signature> = signing.apkContentsSigners ?: return null
        val certs = signers.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).toHex() }
        return Identity(info.packageName, PackageInfoCompat.getLongVersionCode(info), certs)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
