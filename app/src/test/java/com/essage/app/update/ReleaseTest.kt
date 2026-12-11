package com.essage.app.update

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Made-up releases in the shape GitHub's API gives (org.json needs Robolectric). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ReleaseTest {

    private fun expectError(expected: UpdateError, block: () -> Unit) {
        try {
            block()
            fail("expected $expected")
        } catch (e: UpdateException) {
            assertEquals(expected, e.error)
        }
    }

    @Test
    fun parsesARelease() {
        val release = ReleaseJson.parse(Fixtures.releaseJson())
        assertEquals("v9.9.9", release.tag)
        assertEquals("Essage 9.9.9", release.name)
        assertEquals(2, release.assets.size)
        val apk = release.assets.first { it.name.endsWith(".apk") }
        assertEquals(Fixtures.APK_SIZE, apk.size)
        assertEquals(Fixtures.APK_SHA, apk.sha256)
    }

    @Test
    fun garbageIsABadRelease() = expectError(UpdateError.BadRelease) { ReleaseJson.parse("<html>rate limited</html>") }

    @Test
    fun aNewerReleaseIsOffered() {
        val offer = UpdateOffers.offer(ReleaseJson.parse(Fixtures.releaseJson()), installedVersionCode = 9000)!!
        assertEquals("9.9.9", offer.versionName)
        assertEquals(9999L, offer.versionCode)
        assertEquals(Fixtures.APK_NAME, offer.apk.name)
        assertEquals("SHA256SUMS.txt", offer.checksums.name)
    }

    @Test
    fun theSameOrAnOlderReleaseIsNot() {
        val release = ReleaseJson.parse(Fixtures.releaseJson())
        assertNull(UpdateOffers.offer(release, installedVersionCode = 9999))
        assertNull(UpdateOffers.offer(release, installedVersionCode = 10_000))
    }

    @Test
    fun draftsAndPreReleasesAreSkipped() {
        assertNull(UpdateOffers.offer(ReleaseJson.parse(Fixtures.releaseJson(prerelease = true)), 1))
        assertNull(UpdateOffers.offer(ReleaseJson.parse(Fixtures.releaseJson(draft = true)), 1))
    }

    @Test
    fun aReleaseWithoutChecksumsIsRefused() = expectError(UpdateError.NoChecksum) {
        UpdateOffers.offer(ReleaseJson.parse(Fixtures.releaseJson(withSums = false)), 1)
    }

    @Test
    fun aReleaseWithoutAnApkIsRefused() = expectError(UpdateError.BadRelease) {
        UpdateOffers.offer(ReleaseJson.parse(Fixtures.releaseJson(apkName = "notes.pdf")), 1)
    }

    @Test
    fun plainHttpLinksAreRefused() = expectError(UpdateError.BadRelease) {
        UpdateOffers.offer(ReleaseJson.parse(Fixtures.releaseJson(apkUrl = "http://example.com/essage-9.9.9-9999.apk")), 1)
    }

    @Test
    fun apkNamesAreRead() {
        assertEquals("0.0.2" to 1012L, UpdateOffers.parseApkName("essage-0.0.2-1012.apk"))
        assertEquals("1.10.0" to 20001L, UpdateOffers.parseApkName("essage-1.10.0-20001.apk"))
        assertNull(UpdateOffers.parseApkName("essage-0.0.2-1012.apk.zip"))
        assertNull(UpdateOffers.parseApkName("other-0.0.2-1012.apk"))
        assertNull(UpdateOffers.parseApkName("essage-../../x-1012.apk"))
        assertNull(UpdateOffers.parseApkName("essage-0.0.2-99999999999.apk"))
    }

    @Test
    fun checksumsAreFoundByExactName() {
        val sha = "a".repeat(64)
        val other = "b".repeat(64)
        val text = "﻿$other  essage-9.9.9-9998.apk\r\n${sha.uppercase()} *essage-9.9.9-9999.apk\r\n"
        assertEquals(sha, Sha256Sums.expected(text, "essage-9.9.9-9999.apk"))
        assertEquals(other, Sha256Sums.expected(text, "essage-9.9.9-9998.apk"))
        assertNull(Sha256Sums.expected(text, "essage-9.9.9-999.apk"))
    }

    @Test
    fun checksumsThatDisagreeCountForNothing() {
        val text = "${"a".repeat(64)}  essage-9.9.9-9999.apk\n${"b".repeat(64)}  essage-9.9.9-9999.apk\n"
        assertNull(Sha256Sums.expected(text, "essage-9.9.9-9999.apk"))
        // The same line twice is fine.
        val twice = "${"a".repeat(64)}  essage-9.9.9-9999.apk\n${"a".repeat(64)}  essage-9.9.9-9999.apk\n"
        assertEquals("a".repeat(64), Sha256Sums.expected(twice, "essage-9.9.9-9999.apk"))
    }

    @Test
    fun malformedChecksumLinesAreIgnored() {
        assertNull(Sha256Sums.expected("abc  essage-9.9.9-9999.apk\n", "essage-9.9.9-9999.apk"))
        assertNull(Sha256Sums.expected("", "essage-9.9.9-9999.apk"))
    }

    @Test
    fun notesStopBeforeTheVerificationTable() {
        val blocks = ReleaseNotes.blocks(Fixtures.NOTES)
        assertEquals(
            listOf(
                NoteBlock.Heading("New"),
                NoteBlock.Bullet("A pocket calendar, made up for this test."),
                NoteBlock.Bullet("Links read as their text: the guide."),
                NoteBlock.Heading("Fixed"),
                NoteBlock.Paragraph("Scrolling no longer jumps."),
            ),
            blocks,
        )
    }

    @Test
    fun notesStopAtATableEvenWithoutAHeading() {
        assertEquals(listOf(NoteBlock.Paragraph("Small fixes.")), ReleaseNotes.blocks("Small fixes.\n\n| a | b |\n| - | - |\n"))
        assertEquals(emptyList<NoteBlock>(), ReleaseNotes.blocks(""))
    }
}

/** A made-up release, never a real one. */
internal object Fixtures {
    const val APK_NAME = "essage-9.9.9-9999.apk"
    const val APK_SIZE = 4096L
    val APK_SHA = "c".repeat(64)

    const val NOTES = "**New**\n- A pocket calendar, made up for this test.\n- Links read as their text: [the guide](https://example.com/guide).\n\n" +
        "## Fixed\nScrolling no longer jumps.\n\n**Verify the download**\n\n| | |\n| --- | --- |\n| APK SHA-256 | `abc` |\n"

    fun releaseJson(
        draft: Boolean = false,
        prerelease: Boolean = false,
        withSums: Boolean = true,
        apkName: String = APK_NAME,
        apkUrl: String = "https://github.com/example/Essage/releases/download/v9.9.9/$apkName",
        apkSize: Long = APK_SIZE,
        apkSha: String? = APK_SHA,
    ): String {
        val apk = """{"name":"$apkName","size":$apkSize,"browser_download_url":"$apkUrl"${apkSha?.let { ",\"digest\":\"sha256:$it\"" } ?: ""}}"""
        val sums = """{"name":"SHA256SUMS.txt","size":88,"browser_download_url":"https://github.com/example/Essage/releases/download/v9.9.9/SHA256SUMS.txt"}"""
        val assets = listOfNotNull(apk, sums.takeIf { withSums }).joinToString(",")
        val body = org.json.JSONObject.quote(NOTES)
        return """{"tag_name":"v9.9.9","name":"Essage 9.9.9","body":$body,"html_url":"https://github.com/example/Essage/releases/tag/v9.9.9",""" +
            """"draft":$draft,"prerelease":$prerelease,"assets":[$assets]}"""
    }
}
