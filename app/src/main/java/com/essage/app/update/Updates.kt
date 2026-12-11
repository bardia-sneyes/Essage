package com.essage.app.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where an update is, from nothing to do to waiting on Android's installer. */
sealed interface UpdatePhase {
    data object Idle : UpdatePhase
    data class Downloading(val done: Long, val total: Long) : UpdatePhase
    data object Verifying : UpdatePhase

    /** Downloaded and verified; Install hands it to Android. */
    data object Ready : UpdatePhase

    /** Android needs "Install unknown apps" allowed for Essage first. */
    data object NeedsPermission : UpdatePhase

    /** Handed to Android; [confirming] while its confirmation screen is up (or could not be shown). */
    data class Installing(val confirming: Boolean) : UpdatePhase
}

/** Everything the updates card shows. */
data class UpdateUi(
    /** Null until this app's own identity has been read. */
    val support: UpdateSupport? = null,
    val currentVersion: String = "",
    val checking: Boolean = false,
    val lastChecked: Long? = null,
    /** A newer release, once a check found one. */
    val offer: UpdateOffer? = null,
    val phase: UpdatePhase = UpdatePhase.Idle,
    val error: UpdateError? = null,
) {
    val updateAvailable: Boolean get() = support == UpdateSupport.Supported && offer != null
}

/**
 * Checks GitHub for a newer Essage, downloads it, checks it and hands it to Android to install.
 *
 * A check asks for the latest release only (with the last ETag, so an unchanged answer is free).
 * The APK is installed only if its size and SHA-256 match the release's SHA256SUMS.txt (and
 * GitHub's own digest, when it gives one), it is com.essage with the version the release named
 * and newer than this one, and it is signed with the same release key as the installed app.
 * Anything else is deleted. Debug and preview builds, and copies signed with another key, can't
 * take release updates at all, and say so instead.
 */
class Updates(
    private val context: Context,
    private val scope: CoroutineScope,
    private val github: GitHubReleases = GitHubReleases(),
    private val now: () -> Long = System::currentTimeMillis,
    /** This app as installed; a seam for tests, which can't sign anything with the release key. */
    private val identity: (Context) -> ApkVerifier.Identity = ApkVerifier::installed,
    /** What a downloaded APK says it is. */
    private val archive: (Context, File) -> ApkVerifier.Identity? = ApkVerifier::archive,
    /** Whether "Install unknown apps" is allowed for Essage. */
    private val canInstall: (Context) -> Boolean = { it.packageManager.canRequestPackageInstalls() },
    /** Hands the APK to Android. */
    private val installer: (Context, File) -> Unit = UpdateInstaller::install,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val dir = File(context.noBackupFilesDir, "updates")
    private val state = MutableStateFlow(UpdateUi())
    val ui: StateFlow<UpdateUi> = state.asStateFlow()

    /** One check or download at a time. */
    private val busy = Mutex()
    private var work: Job? = null
    private var installed: ApkVerifier.Identity? = null

    @Volatile private var confirmation: Intent? = null

    private val loaded: Job = scope.launch(Dispatchers.IO) { load() }

    /** Reads this app's identity, the last release seen and any download, and clears out old ones. */
    private fun load() {
        val me = try {
            identity(context)
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Can't read this app's own package", e)
            return
        }
        installed = me
        val offer = cachedRelease()?.let { offerOrNull(it, me.versionCode) }
        val apk = offer?.let { File(dir, it.apk.name) }
        val ready = apk != null && apk.isFile && prefs.getString(KEY_VERIFIED, null) == "${offer.apk.name}:${apk.length()}"
        // After an update the release is this app itself: its files and marks go.
        dir.listFiles()?.forEach { file ->
            val keep = offer != null && (file.name == offer.apk.name + PART || (ready && file.name == offer.apk.name))
            if (!keep) file.delete()
        }
        if (!ready) prefs.edit { remove(KEY_VERIFIED).remove(KEY_VERIFIED_SHA) }
        state.update {
            it.copy(
                support = ApkVerifier.support(me),
                currentVersion = versionName(),
                lastChecked = prefs.getLong(KEY_LAST_CHECK, 0).takeIf { t -> t > 0 },
                offer = offer,
                // The installer's answer can arrive before this (it starts the process): keep it.
                phase = if (it.phase != UpdatePhase.Idle) it.phase else if (ready) UpdatePhase.Ready else UpdatePhase.Idle,
            )
        }
    }

    /** "Check for updates": asks GitHub now and shows any failure. */
    fun check() {
        if (state.value.checking || state.value.support != UpdateSupport.Supported) return
        scope.launch(Dispatchers.IO) { runCheck(manual = true) }
    }

    /**
     * The polite automatic check, when the app comes to the foreground: at most about once a
     * week, later after a failure, and not at all with [enabled] off. Failures stay quiet.
     */
    fun maybeCheckInBackground(enabled: Boolean) {
        if (!enabled) return
        scope.launch(Dispatchers.IO) {
            loaded.join()
            if (state.value.support != UpdateSupport.Supported) return@launch
            if (now() < prefs.getLong(KEY_NEXT_AUTO, 0)) return@launch
            runCheck(manual = false)
        }
    }

    private suspend fun runCheck(manual: Boolean) {
        loaded.join()
        val me = installed ?: return
        if (!busy.tryLock()) return
        try {
            state.update { it.copy(checking = true, error = if (manual) null else it.error) }
            val json = when (val answer = github.latest(prefs.getString(KEY_ETAG, null).takeIf { cachedRelease() != null })) {
                is GitHubReleases.Latest.Fresh -> {
                    prefs.edit { putString(KEY_ETAG, answer.etag).putString(KEY_RELEASE, answer.json) }
                    answer.json
                }
                GitHubReleases.Latest.NotModified -> cachedRelease() ?: throw UpdateException(UpdateError.BadRelease)
            }
            val offer = UpdateOffers.offer(ReleaseJson.parse(json), me.versionCode)
            val checkedAt = now()
            prefs.edit { putLong(KEY_LAST_CHECK, checkedAt).putLong(KEY_NEXT_AUTO, checkedAt + AUTO_INTERVAL_MILLIS) }
            val before = state.value.offer
            if (before != null && before.apk != offer?.apk) {
                File(dir, before.apk.name).delete()
                File(dir, before.apk.name + PART).delete()
                prefs.edit { remove(KEY_VERIFIED).remove(KEY_VERIFIED_SHA) }
            }
            state.update {
                val sameOffer = it.offer?.apk == offer?.apk
                it.copy(
                    lastChecked = checkedAt,
                    offer = offer,
                    // A different release makes the one downloaded before useless.
                    phase = if (sameOffer) it.phase else UpdatePhase.Idle,
                    error = null,
                )
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            val error = (e as? UpdateException)?.error ?: if (e is IOException) UpdateError.Offline else UpdateError.BadRelease
            Log.w(TAG, "Update check failed: $error", e)
            val retryAt = (error as? UpdateError.RateLimited)?.retryAtMillis ?: (now() + AUTO_RETRY_MILLIS)
            prefs.edit { putLong(KEY_NEXT_AUTO, maxOf(retryAt, now() + MIN_RETRY_MILLIS)) }
            if (manual) state.update { it.copy(error = error) }
        } finally {
            busy.unlock()
            state.update { it.copy(checking = false) }
        }
    }

    /**
     * Downloads and verifies the offered APK; a dropped download picks up where it stopped.
     * With [install], a verified download goes straight on to [install], as the card's button promises.
     */
    fun download(install: Boolean = false) {
        val offer = state.value.offer ?: return
        if (state.value.support != UpdateSupport.Supported) return
        // A tap as the last try is ending (its error already showing) waits for it rather than being lost.
        val previous = work
        work = scope.launch(Dispatchers.IO) {
            try {
                previous?.join()
            } catch (e: CancellationException) {
                previous?.cancel()
                throw e
            }
            // After a check still finishing, if one is; then only if this offer still stands.
            busy.lock()
            val part = File(dir, offer.apk.name + PART)
            try {
                if (state.value.offer != offer || state.value.phase != UpdatePhase.Idle) return@launch
                state.update { it.copy(phase = UpdatePhase.Downloading(part.length(), offer.apk.size), error = null) }
                val sums = github.text(offer.checksums.downloadUrl)
                val expected = Sha256Sums.expected(sums, offer.apk.name) ?: throw UpdateException(UpdateError.NoChecksum)
                // GitHub's own digest of the file, when it reports one, must agree with the release's list.
                if (offer.apk.sha256 != null && offer.apk.sha256 != expected) throw UpdateException(UpdateError.BadRelease)
                if (!dir.isDirectory && !dir.mkdirs()) throw UpdateException(UpdateError.Storage)
                if (dir.usableSpace < (offer.apk.size - part.length()) + SPACE_MARGIN_BYTES) throw UpdateException(UpdateError.NoSpace)
                var shown = -1L
                github.download(offer.apk.downloadUrl, part, offer.apk.size) { done ->
                    // About two hundred updates over the whole download, not one per chunk.
                    val step = done * 200 / offer.apk.size
                    if (step != shown) {
                        shown = step
                        state.update { it.copy(phase = UpdatePhase.Downloading(done, offer.apk.size)) }
                    }
                }
                state.update { it.copy(phase = UpdatePhase.Verifying) }
                if (ApkVerifier.sha256(part) != expected) {
                    part.delete()
                    throw UpdateException(UpdateError.Corrupt)
                }
                val apk = File(dir, offer.apk.name)
                if (!part.renameTo(apk)) throw UpdateException(UpdateError.Storage)
                verifyArchive(apk, offer, expected)
                prefs.edit { putString(KEY_VERIFIED, "${offer.apk.name}:${apk.length()}").putString(KEY_VERIFIED_SHA, expected) }
                state.update { it.copy(phase = UpdatePhase.Ready) }
                // Queued behind this lock, so it starts once the download lets go.
                if (install) this@Updates.install()
            } catch (e: CancellationException) {
                // Cancelled on purpose: nothing half-done is kept.
                part.delete()
                state.update { it.copy(phase = UpdatePhase.Idle) }
                throw e
            } catch (e: UpdateException) {
                Log.w(TAG, "Update download failed: ${e.error}")
                // What arrived is kept to resume from, unless the file itself proved wrong.
                if (e.error in WRONG_FILE) part.delete()
                state.update { it.copy(phase = UpdatePhase.Idle, error = e.error) }
            } catch (e: Exception) {
                // Anything unforeseen still leaves the card usable, never stuck mid-download.
                Log.w(TAG, "Update download failed", e)
                state.update { it.copy(phase = UpdatePhase.Idle, error = UpdateError.Storage) }
            } finally {
                busy.unlock()
            }
        }
    }

    /** Stops a download and deletes what it got. */
    fun cancel() {
        work?.cancel()
    }

    /** Hands the verified APK to Android, after asking for "Install unknown apps" if it isn't allowed. */
    fun install() {
        val offer = state.value.offer ?: return
        val phase = state.value.phase
        if (phase != UpdatePhase.Ready && phase != UpdatePhase.NeedsPermission) return
        scope.launch(Dispatchers.IO) {
            busy.lock()
            try {
                // A second tap waits here, then finds the first one already under way.
                val current = state.value.phase
                if (state.value.offer != offer || (current != UpdatePhase.Ready && current != UpdatePhase.NeedsPermission)) return@launch
                val apk = File(dir, offer.apk.name)
                // Checked again right before installing, not trusted from when it was downloaded.
                val expected = prefs.getString(KEY_VERIFIED_SHA, null)
                if (!apk.isFile || expected == null || ApkVerifier.sha256(apk) != expected) {
                    apk.delete()
                    throw UpdateException(UpdateError.Corrupt)
                }
                verifyArchive(apk, offer, expected)
                if (!canInstall(context)) {
                    state.update { it.copy(phase = UpdatePhase.NeedsPermission, error = null) }
                    return@launch
                }
                state.update { it.copy(phase = UpdatePhase.Installing(confirming = false), error = null) }
                installer(context, apk)
            } catch (e: UpdateException) {
                state.update { it.copy(phase = UpdatePhase.Idle, error = e.error) }
            } catch (e: SecurityException) {
                Log.w(TAG, "Couldn't start the install", e)
                state.update { it.copy(phase = UpdatePhase.NeedsPermission) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Couldn't start the install", e)
                state.update { it.copy(phase = UpdatePhase.Ready, error = UpdateError.InstallFailed(PackageInstaller.STATUS_FAILURE, e.message)) }
            } finally {
                busy.unlock()
            }
        }
    }

    /** Android's "Install unknown apps" screen for Essage; [install] runs again on return once it's allowed. */
    fun openInstallPermission(activity: Context) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No screen for install permission", e)
            activity.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        }
    }

    /** Back on screen: carries on an install that was waiting for the permission. */
    fun onResume() {
        val phase = state.value.phase
        if (phase == UpdatePhase.NeedsPermission && canInstall(context)) install()
        // Left Android's prompt without an answer, and the session is gone: offer Install again.
        if (phase is UpdatePhase.Installing && !sessionAlive()) {
            confirmation = null
            state.update { if (it.phase is UpdatePhase.Installing) it.copy(phase = UpdatePhase.Ready) else it }
        }
    }

    /** Shows Android's confirmation again, if it couldn't be shown or was put behind other apps. */
    fun continueInstall(activity: Context) {
        val intent = confirmation ?: return
        try {
            activity.startActivity(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Installer confirmation is gone", e)
            confirmation = null
            state.update { it.copy(phase = UpdatePhase.Ready) }
        }
    }

    /** Android wants the person to confirm; shows its screen (the card offers it again if it can't open). */
    internal suspend fun onConfirmationNeeded(intent: Intent) {
        // In a fresh process, what was loaded from disk mustn't land on top of this.
        loaded.join()
        confirmation = intent
        state.update { it.copy(phase = UpdatePhase.Installing(confirming = true)) }
        try {
            context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Couldn't show the installer's confirmation", e)
        }
    }

    internal suspend fun onInstallResult(status: Int, message: String?) {
        loaded.join()
        confirmation = null
        state.update {
            when (status) {
                PackageInstaller.STATUS_SUCCESS -> it.copy(phase = UpdatePhase.Idle, offer = null, error = null)
                PackageInstaller.STATUS_FAILURE_ABORTED -> it.copy(phase = UpdatePhase.Ready, error = UpdateError.InstallCancelled)
                else -> it.copy(phase = UpdatePhase.Ready, error = UpdateError.InstallFailed(status, message))
            }
        }
    }

    /** Puts away the last failure's message. */
    fun dismissError() = state.update { it.copy(error = null) }

    private fun verifyArchive(apk: File, offer: UpdateOffer, expected: String) {
        val me = installed ?: throw UpdateException(UpdateError.NotGenuine)
        val found = archive(context, apk)
        if (found == null || !ApkVerifier.mayReplace(found, me, offer.versionCode)) {
            Log.w(TAG, "Refused ${offer.apk.name} ($expected): $found")
            apk.delete()
            prefs.edit { remove(KEY_VERIFIED).remove(KEY_VERIFIED_SHA) }
            throw UpdateException(UpdateError.NotGenuine)
        }
    }

    private fun sessionAlive(): Boolean = try {
        context.packageManager.packageInstaller.mySessions.isNotEmpty()
    } catch (e: RuntimeException) {
        true
    }

    private fun cachedRelease(): String? = prefs.getString(KEY_RELEASE, null)

    private fun offerOrNull(json: String, versionCode: Long): UpdateOffer? = try {
        UpdateOffers.offer(ReleaseJson.parse(json), versionCode)
    } catch (e: UpdateException) {
        null
    }

    private fun versionName(): String = try {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName.orEmpty()
    } catch (e: PackageManager.NameNotFoundException) {
        ""
    }

    private companion object {
        const val TAG = "Updates"
        const val PREFS = "updates"
        const val PART = ".part"
        const val KEY_ETAG = "etag"
        const val KEY_RELEASE = "release_json"
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_NEXT_AUTO = "next_auto_check"
        const val KEY_VERIFIED = "verified_apk"
        const val KEY_VERIFIED_SHA = "verified_sha256"
        const val AUTO_INTERVAL_MILLIS = 7L * 24 * 60 * 60 * 1000
        const val AUTO_RETRY_MILLIS = 12L * 60 * 60 * 1000
        const val MIN_RETRY_MILLIS = 15L * 60 * 1000
        const val SPACE_MARGIN_BYTES = 32L * 1024 * 1024

        /** Failures that mean the file (not the connection) is wrong: a partial download of it is useless. */
        val WRONG_FILE = setOf(UpdateError.Corrupt, UpdateError.NotGenuine, UpdateError.BadRelease, UpdateError.NoChecksum)
    }
}
