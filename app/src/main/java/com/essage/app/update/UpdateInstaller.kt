package com.essage.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.IntentCompat
import com.essage.app.essageApp
import java.io.File
import kotlinx.coroutines.launch

/** Hands a verified APK to Android's [PackageInstaller]; the result comes back to [UpdateInstallReceiver]. */
internal object UpdateInstaller {
    const val ACTION_RESULT = "com.essage.app.update.INSTALL_RESULT"

    /** Writes [apk] into a new install session and commits it. Android then asks the person to confirm. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        // A session left from before (the process died mid-install) would only get in the way.
        installer.mySessions.forEach { old -> runCatching { installer.abandonSession(old.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ApkVerifier.PACKAGE)
            setSize(apk.length())
            setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("essage.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                }
                val callback = Intent(context, UpdateInstallReceiver::class.java).setAction(ACTION_RESULT).setPackage(context.packageName)
                // Mutable: the installer fills in the status and, when it needs one, the confirmation screen.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }
}

/** Android's answer to an install session: a screen to confirm it, or how it ended. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateInstaller.ACTION_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val app = context.essageApp
        val updates = app.updates
        val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
        Log.i("Updates", "Installer status $status")
        val pending = goAsync()
        app.appScope.launch {
            try {
                when {
                    status != PackageInstaller.STATUS_PENDING_USER_ACTION -> updates.onInstallResult(status, message)
                    confirm == null -> updates.onInstallResult(PackageInstaller.STATUS_FAILURE, message)
                    else -> updates.onConfirmationNeeded(confirm)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
