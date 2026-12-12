package com.essage.app.brands

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.essage.app.update.ApkVerifier
import com.essage.app.update.GitHubReleases
import com.essage.app.update.UpdateError
import com.essage.app.update.UpdateException
import com.essage.core.telephony.Brand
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
import org.json.JSONException

/** Why the list couldn't be fetched. */
enum class BrandsError { Offline, Storage, BadList }

/** What the "Business names and logos" setting shows under its switch. */
data class BrandsUi(
    val loading: Boolean = false,
    /** How many businesses the list on the phone recognises; null without a list. */
    val known: Int? = null,
    val updatedAt: Long? = null,
    val error: BrandsError? = null,
    /** Goes up whenever a sender may be shown differently. */
    val revision: Int = 0,
)

/**
 * Names and logos for businesses that text from a number: off until the person turns it on, then
 * one signed list is downloaded from GitHub and looked up on the phone. Everyone gets the same
 * whole list, so the download says nothing about who texts them. Turning it off goes back to
 * numbers at once and stops the checks; the list stays on the phone for next time.
 */
class Brands(
    context: Context,
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    /** The app's language, so names follow it. */
    private val persian: () -> Boolean,
    /** Senders may be shown differently now. */
    private val onChange: () -> Unit,
    private val github: GitHubReleases = GitHubReleases(),
    private val publicKey: String = BrandManifest.PUBLIC_KEY,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val root = File(context.noBackupFilesDir, "brands")
    private val state = MutableStateFlow(BrandsUi())
    val ui: StateFlow<BrandsUi> = state.asStateFlow()

    private val busy = Mutex()
    private val lock = Any()
    private var opened = false
    @Volatile private var pack: BrandPack? = null

    /** Senders the person wants to see as they are, as [BrandSender.canonical] writes them. */
    @Volatile private var hidden: Set<String> = prefs.getStringSet(KEY_HIDDEN, null).orEmpty().toSet()

    /** The business [address] is shown as; null when names are off, it isn't listed or was turned off for it. */
    fun find(address: String): Brand? {
        if (!enabled()) return null
        val sender = BrandSender.canonical(address)
        if (sender in hidden) return null
        return current()?.of(sender)?.localized()
    }

    /** The business [address] would be shown as, had the person not turned it off for this sender. */
    fun hiddenFor(address: String): Brand? {
        if (!enabled()) return null
        val sender = BrandSender.canonical(address)
        return if (sender in hidden) current()?.of(sender)?.localized() else null
    }

    /** A business by its id, from memory only, so a screen can show it on its first frame. */
    fun loaded(id: String): Brand? = if (enabled()) pack?.byId(id)?.localized() else null

    /** The whole list, to find a business's name in a text; empty while names are off. Blocking the first time. */
    fun listed(): List<ListedBrand> = if (enabled()) current()?.brands.orEmpty() else emptyList()

    /** [listed] as it is shown, in the app's language. */
    fun shown(brand: ListedBrand): Brand = brand.localized()

    /** "Show the number instead" for one sender, or back to its name. */
    fun setHidden(address: String, hide: Boolean) {
        val sender = BrandSender.canonical(address)
        synchronized(lock) {
            hidden = if (hide) hidden + sender else hidden - sender
            prefs.edit { putStringSet(KEY_HIDDEN, hidden) }
        }
        changed()
    }

    /** The switch was turned on or off. */
    fun onEnabledChanged(): Job = scope.launch(Dispatchers.IO) {
        current()
        changed()
        if (enabled()) refresh(force = pack == null)
    }

    /** "Try again". */
    fun retry(): Job = scope.launch(Dispatchers.IO) { refresh(force = true) }

    /** The app's language changed, and the names with it. */
    fun onLanguageChanged() {
        if (enabled()) changed()
    }

    /** When the app comes to the foreground: asks for a newer list about once a week, and only while names are on. */
    fun maybeCheckInBackground() {
        if (!enabled()) return
        scope.launch(Dispatchers.IO) { refresh(force = false) }
    }

    private suspend fun refresh(force: Boolean) = busy.withLock {
        val installed = prefs.getInt(KEY_VERSION, 0).takeIf { current() != null } ?: 0
        if (!enabled() || (!force && now() < prefs.getLong(KEY_NEXT_CHECK, 0))) return@withLock
        state.update { it.copy(loading = true, error = null) }
        val error = try {
            val manifest = BrandManifest.open(github.text(MANIFEST_URL), publicKey)
            if (manifest.version > installed) install(manifest)
            prefs.edit { putLong(KEY_UPDATED, now()).putLong(KEY_NEXT_CHECK, now() + CHECK_INTERVAL_MILLIS) }
            null
        } catch (e: Exception) {
            if (e is CancellationException) {
                state.update { it.copy(loading = false) }
                throw e
            }
            Log.w(TAG, "Could not fetch the business list", e)
            prefs.edit { putLong(KEY_NEXT_CHECK, now() + RETRY_INTERVAL_MILLIS) }
            errorOf(e)
        }
        state.update {
            it.copy(
                loading = false,
                known = pack?.known,
                updatedAt = prefs.getLong(KEY_UPDATED, 0).takeIf { t -> t > 0 },
                // With a list already here, a check that failed on its own is tried again later, quietly.
                error = error?.takeIf { force || pack == null },
            )
        }
    }

    private suspend fun install(manifest: BrandManifest) {
        if (!root.isDirectory && !root.mkdirs()) throw IOException("Can't create $root")
        val zip = File(root, "download.zip")
        val fresh = File(root, "new")
        try {
            fresh.deleteRecursively()
            zip.delete()
            github.download(zipUrl(manifest.version), zip, manifest.size) {}
            if (ApkVerifier.sha256(zip) != manifest.sha256) throw BadBrandPackException("Wrong checksum")
            BrandZip.unpack(zip, fresh)
            // Read before it replaces the list in use, so one that can't be read never does.
            BrandPack.parse(File(fresh, BrandPack.FILE).readText(), fresh)
            val dir = dir(manifest.version)
            dir.deleteRecursively()
            if (!fresh.renameTo(dir)) throw IOException("Can't move the list into place")
            val ready = BrandPack.parse(File(dir, BrandPack.FILE).readText(), dir)
            synchronized(lock) {
                prefs.edit(commit = true) { putInt(KEY_VERSION, manifest.version) }
                pack = ready
                opened = true
            }
            changed()
            root.listFiles()?.filter { it.isDirectory && it != dir }?.forEach { it.deleteRecursively() }
        } finally {
            zip.delete()
            fresh.deleteRecursively()
        }
    }

    /** The list on the phone, read from disk the first time. Blocking. */
    private fun current(): BrandPack? {
        if (opened) return pack
        synchronized(lock) {
            if (opened) return pack
            val version = prefs.getInt(KEY_VERSION, 0)
            if (version > 0) {
                val dir = dir(version)
                pack = try {
                    BrandPack.parse(File(dir, BrandPack.FILE).readText(), dir)
                } catch (e: IOException) {
                    Log.w(TAG, "The business list is gone", e)
                    null
                } catch (e: JSONException) {
                    Log.w(TAG, "Can't read the business list", e)
                    null
                }
            }
            opened = true
            state.update { it.copy(known = pack?.known, updatedAt = prefs.getLong(KEY_UPDATED, 0).takeIf { t -> t > 0 }) }
        }
        return pack
    }

    private fun changed() {
        state.update { it.copy(revision = it.revision + 1, known = pack?.known) }
        onChange()
    }

    private fun dir(version: Int) = File(root, "v$version")

    private fun ListedBrand.localized() = Brand(id, if (persian()) fa else en, lightArgb, darkArgb, logo?.path)

    private fun errorOf(e: Exception): BrandsError = when (e) {
        is UpdateException -> when (e.error) {
            UpdateError.NoSpace, UpdateError.Storage -> BrandsError.Storage
            UpdateError.Corrupt, UpdateError.BadRelease -> BrandsError.BadList
            else -> BrandsError.Offline
        }
        is BadBrandPackException, is JSONException -> BrandsError.BadList
        else -> BrandsError.Storage
    }

    companion object {
        const val REPOSITORY = "bardia-sneyes/Essage-brands"
        const val MANIFEST_URL = "https://github.com/$REPOSITORY/releases/latest/download/pack.json"
        fun zipUrl(version: Int) = "https://github.com/$REPOSITORY/releases/download/v$version/brands.zip"
        private const val TAG = "Brands"
        private const val PREFS = "brands"
        private const val KEY_VERSION = "version"
        private const val KEY_UPDATED = "updated"
        private const val KEY_NEXT_CHECK = "next_check"
        private const val KEY_HIDDEN = "hidden"
        private const val CHECK_INTERVAL_MILLIS = 7L * 24 * 60 * 60 * 1000
        private const val RETRY_INTERVAL_MILLIS = 12L * 60 * 60 * 1000
    }
}
