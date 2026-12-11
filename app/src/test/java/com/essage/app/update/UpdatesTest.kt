package com.essage.app.update

import android.app.Application
import android.content.Context
import android.content.pm.PackageInstaller
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The whole update flow against a fake GitHub, with made-up releases and bytes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class UpdatesTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var clock = FakeGitHub.NOW

    private val apkBytes = ByteArray(Fixtures.APK_SIZE.toInt()) { (it * 31 % 256).toByte() }
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }
    private val release = ApkVerifier.RELEASE_CERT_SHA256
    private val installed = ApkVerifier.Identity("com.essage", 1012, listOf(release))

    private var archiveIdentity: ApkVerifier.Identity? = ApkVerifier.Identity("com.essage", 9999, listOf(release))
    private var mayInstall = true
    private val handedToAndroid = java.util.concurrent.CopyOnWriteArrayList<File>()

    private var latest = FakeResponse(200, mapOf("ETag" to "W/\"one\""), Fixtures.releaseJson(apkSha = null).toByteArray())
    private var sums = "$apkSha  ${Fixtures.APK_NAME}\n"
    private var apk = FakeResponse(200, body = apkBytes)

    /** When set, a request for the APK waits for it: a download to cancel mid-way. */
    @Volatile private var latch: java.util.concurrent.CountDownLatch? = null

    private val github = FakeGitHub { request ->
        if (request.url.endsWith(".apk")) latch?.await(5, java.util.concurrent.TimeUnit.SECONDS)
        when {
            request.url == GitHubReleases.LATEST_URL -> latest
            request.url.endsWith("SHA256SUMS.txt") -> FakeResponse(200, body = sums.toByteArray())
            request.url.endsWith(".apk") -> apk
            else -> FakeResponse(404)
        }
    }

    private fun updates(identity: ApkVerifier.Identity = installed) = Updates(
        context = context,
        scope = scope,
        github = github.releases,
        now = { clock },
        identity = { identity },
        archive = { _, _ -> archiveIdentity },
        canInstall = { mayInstall },
        installer = { _, file -> handedToAndroid += file },
    )

    private fun Updates.await(what: String = "state", condition: (UpdateUi) -> Boolean): UpdateUi = runBlocking {
        try {
            withTimeout(10_000) { ui.first(condition) }
        } catch (e: Exception) {
            throw AssertionError("Timed out waiting for $what; last state ${ui.value}", e)
        }
    }

    private val updatesDir get() = File(context.noBackupFilesDir, "updates")

    /** The APK given to the installer: Installing shows just before the hand-over, so wait for it. */
    private fun handedOver(): File = runBlocking {
        withTimeout(10_000) { while (handedToAndroid.isEmpty()) delay(10) }
        handedToAndroid.single()
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun checkDownloadVerifyAndInstall() {
        val updates = updates()
        updates.await("load") { it.support == UpdateSupport.Supported }
        updates.check()
        val found = updates.await("offer") { it.offer != null && !it.checking }
        assertEquals(9999L, found.offer!!.versionCode)
        assertTrue(found.updateAvailable)

        updates.download()
        updates.await("ready") { it.phase == UpdatePhase.Ready }
        assertEquals(listOf(Fixtures.APK_NAME), updatesDir.list()!!.toList())

        updates.install()
        updates.await("installing") { it.phase is UpdatePhase.Installing }
        assertEquals(Fixtures.APK_NAME, handedOver().name)
    }

    /** The card's button says "Download and install": one tap is enough. */
    @Test
    fun downloadAndInstallIsOneTap() {
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download(install = true)
        updates.await("installing") { it.phase is UpdatePhase.Installing }
        assertEquals(Fixtures.APK_NAME, handedOver().name)
    }

    @Test
    fun anUnchangedReleaseCostsNothingAndStillOffers() {
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        latest = FakeResponse(304)
        updates.check()
        updates.await { github.requests.size == 2 && !it.checking }
        assertEquals("W/\"one\"", github.requests.last().headers["If-None-Match"])
        assertTrue(updates.ui.value.offer != null)
        assertNull(updates.ui.value.error)
    }

    @Test
    fun aDownloadThatDoesNotMatchItsChecksumIsDeleted() {
        apk = FakeResponse(200, body = apkBytes.copyOf().also { it[10] = (it[10] + 1).toByte() })
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        val failed = updates.await("error") { it.error != null }
        assertEquals(UpdateError.Corrupt, failed.error)
        assertEquals(UpdatePhase.Idle, failed.phase)
        assertTrue(updatesDir.list().isNullOrEmpty())
    }

    @Test
    fun anApkSignedByAnyoneElseIsDeleted() {
        archiveIdentity = ApkVerifier.Identity("com.essage", 9999, listOf("0".repeat(64)))
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        assertEquals(UpdateError.NotGenuine, updates.await { it.error != null }.error)
        assertTrue(updatesDir.list().isNullOrEmpty())
        assertTrue(handedToAndroid.isEmpty())
    }

    @Test
    fun anApkAndroidCannotReadIsDeleted() {
        archiveIdentity = null
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        assertEquals(UpdateError.NotGenuine, updates.await { it.error != null }.error)
        assertTrue(updatesDir.list().isNullOrEmpty())
    }

    @Test
    fun githubsDigestMustAgreeWithTheChecksumFile() {
        latest = FakeResponse(200, body = Fixtures.releaseJson(apkSha = "d".repeat(64)).toByteArray())
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        assertEquals(UpdateError.BadRelease, updates.await { it.error != null }.error)
        // Nothing was downloaded: the APK was never asked for.
        assertTrue(github.requests.none { it.url.endsWith(".apk") })
    }

    @Test
    fun aChecksumFileWithoutTheApkIsRefused() {
        sums = "${"e".repeat(64)}  essage-9.9.9-9998.apk\n"
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        assertEquals(UpdateError.NoChecksum, updates.await { it.error != null }.error)
    }

    @Test
    fun aDroppedDownloadKeepsItsPartAndResumes() {
        apk = FakeResponse(200, body = apkBytes, dropAfter = 1000)
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        assertEquals(UpdateError.Offline, updates.await { it.error != null }.error)
        assertEquals(1000L, File(updatesDir, Fixtures.APK_NAME + ".part").length())

        apk = FakeResponse(206, mapOf("Content-Range" to "bytes 1000-4095/4096"), apkBytes.copyOfRange(1000, apkBytes.size))
        updates.download()
        updates.await("ready") { it.phase == UpdatePhase.Ready }
        assertEquals("bytes=1000-", github.requests.last().headers["Range"])
    }

    @Test
    fun withoutInstallPermissionItAsksThenCarriesOn() {
        mayInstall = false
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        updates.await { it.phase == UpdatePhase.Ready }
        updates.install()
        updates.await("permission") { it.phase == UpdatePhase.NeedsPermission }
        assertTrue(handedToAndroid.isEmpty())

        mayInstall = true
        updates.onResume()
        updates.await("installing") { it.phase is UpdatePhase.Installing }
        assertEquals(Fixtures.APK_NAME, handedOver().name)
    }

    @Test
    fun turningDownAndroidsPromptKeepsTheDownload() {
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        updates.await { it.phase == UpdatePhase.Ready }
        updates.install()
        updates.await { it.phase is UpdatePhase.Installing }
        runBlocking { updates.onInstallResult(PackageInstaller.STATUS_FAILURE_ABORTED, null) }
        val after = updates.ui.value
        assertEquals(UpdatePhase.Ready, after.phase)
        assertEquals(UpdateError.InstallCancelled, after.error)
        assertTrue(File(updatesDir, Fixtures.APK_NAME).isFile)
    }

    @Test
    fun aFileChangedAfterVerifyingIsNotInstalled() {
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        updates.await { it.phase == UpdatePhase.Ready }
        File(updatesDir, Fixtures.APK_NAME).appendBytes(byteArrayOf(1))
        updates.install()
        assertEquals(UpdateError.Corrupt, updates.await { it.error != null }.error)
        assertTrue(handedToAndroid.isEmpty())
    }

    @Test
    fun testBuildsNeverAskGitHub() {
        val updates = updates(installed.copy(packageName = "com.essage.debug"))
        assertEquals(UpdateSupport.TestBuild, updates.await { it.support != null }.support)
        updates.check()
        updates.maybeCheckInBackground(enabled = true)
        runBlocking { delay(300) }
        assertTrue(github.requests.isEmpty())
    }

    @Test
    fun theAutomaticCheckIsWeeklyAndQuiet() {
        val updates = updates()
        updates.await { it.support != null }
        updates.maybeCheckInBackground(enabled = false)
        runBlocking { delay(200) }
        assertTrue(github.requests.isEmpty())

        updates.maybeCheckInBackground(enabled = true)
        updates.await { it.offer != null && !it.checking }
        updates.maybeCheckInBackground(enabled = true)
        runBlocking { delay(300) }
        assertEquals(1, github.requests.size)

        // A week and a day later it asks again, with the ETag so an unchanged answer is free.
        clock += 8L * 24 * 60 * 60 * 1000
        updates.maybeCheckInBackground(enabled = true)
        updates.await("second check") { github.requests.size == 2 && !it.checking }
        assertEquals("W/\"one\"", github.requests.last().headers["If-None-Match"])
    }

    /**
     * Android stops the app to replace it, so the old process may never hear "installed". The new
     * version starts clean all the same: no offer, no badge, nothing left on disk.
     */
    @Test
    fun afterTheUpdateTheNewVersionStartsClean() {
        val old = updates()
        old.await { it.support != null }
        old.check()
        old.await { it.offer != null && !it.checking }
        old.download()
        old.await { it.phase == UpdatePhase.Ready }

        val updated = updates(identity = installed.copy(versionCode = 9999))
        val ui = updated.await { it.support != null }
        assertNull(ui.offer)
        assertEquals(false, ui.updateAvailable)
        assertEquals(UpdatePhase.Idle, ui.phase)
        assertTrue(updatesDir.list().isNullOrEmpty())
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        assertNull(prefs.getString("verified_apk", null))
        assertNull(prefs.getString("verified_sha256", null))

        // And when the answer does reach the new process, it changes nothing.
        runBlocking { updated.onInstallResult(PackageInstaller.STATUS_SUCCESS, null) }
        assertNull(updated.ui.value.offer)
        assertEquals(UpdatePhase.Idle, updated.ui.value.phase)
    }

    /** In a fresh process the installer's answer can come before the saved state is read; it must win. */
    @Test
    fun theInstallersAnswerIsNotOverwrittenByLoading() {
        val first = updates()
        first.await { it.support != null }
        first.check()
        first.await { it.offer != null && !it.checking }
        first.download()
        first.await { it.phase == UpdatePhase.Ready }

        val restarted = updates()
        runBlocking { restarted.onInstallResult(PackageInstaller.STATUS_FAILURE_ABORTED, null) }
        val ui = restarted.await { it.support != null }
        assertEquals(UpdatePhase.Ready, ui.phase)
        assertEquals(UpdateError.InstallCancelled, ui.error)
    }

    @Test
    fun cancellingADownloadDeletesWhatItGot() {
        apk = FakeResponse(200, body = apkBytes, dropAfter = 2000)
        val updates = updates()
        updates.await { it.support != null }
        updates.check()
        updates.await { it.offer != null && !it.checking }
        updates.download()
        updates.await { it.error != null }
        assertTrue(File(updatesDir, Fixtures.APK_NAME + ".part").isFile)

        // A slow answer this time, cancelled while it is under way.
        apk = FakeResponse(200, body = apkBytes)
        val gate = java.util.concurrent.CountDownLatch(1)
        latch = gate
        updates.download()
        updates.await("downloading") { it.phase is UpdatePhase.Downloading }
        updates.cancel()
        gate.countDown()
        updates.await("idle") { it.phase == UpdatePhase.Idle }
        runBlocking { delay(200) }
        assertTrue(updatesDir.list().isNullOrEmpty())
    }

    @Test
    fun aFailedAutomaticCheckShowsNothing() {
        latest = FakeResponse(503)
        val updates = updates()
        updates.await { it.support != null }
        updates.maybeCheckInBackground(enabled = true)
        updates.await { github.requests.isNotEmpty() && !it.checking }
        runBlocking { delay(100) }
        assertNull(updates.ui.value.error)

        updates.check()
        assertEquals(UpdateError.Http(503), updates.await { it.error != null }.error)
    }

    @Test
    fun aNewerInstallClearsTheOldOfferAndItsDownload() {
        val first = updates()
        first.await { it.support != null }
        first.check()
        first.await { it.offer != null && !it.checking }
        first.download()
        first.await { it.phase == UpdatePhase.Ready }

        // The update went in: the next start sees versionCode 9999 installed.
        val restarted = updates(installed.copy(versionCode = 9999))
        val ui = restarted.await { it.support != null }
        assertNull(ui.offer)
        assertTrue(updatesDir.list().isNullOrEmpty())
    }

    @Test
    fun aVerifiedDownloadSurvivesARestart() {
        val first = updates()
        first.await { it.support != null }
        first.check()
        first.await { it.offer != null && !it.checking }
        first.download()
        first.await { it.phase == UpdatePhase.Ready }

        val restarted = updates()
        assertEquals(UpdatePhase.Ready, restarted.await { it.support != null }.phase)
    }
}
