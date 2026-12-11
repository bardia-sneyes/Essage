package com.essage.app.update

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitHubReleasesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val apkUrl = "https://github.com/example/Essage/releases/download/v9.9.9/essage-9.9.9-9999.apk"
    private val cdnUrl = "https://objects.example-cdn.com/signed/essage-9.9.9-9999.apk?token=made-up"
    private val payload = ByteArray(300_000) { (it % 251).toByte() }

    private fun failsWith(expected: UpdateError, block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("expected $expected")
        } catch (e: UpdateException) {
            assertEquals(expected, e.error)
        }
    }

    @Test
    fun latestSendsOnlyAnonymousHeaders() {
        val server = FakeGitHub { FakeResponse(200, mapOf("ETag" to "W/\"abc\""), "{}".toByteArray()) }
        val answer = server.releases.latest(etag = null)
        assertEquals(GitHubReleases.Latest.Fresh("{}", "W/\"abc\""), answer)
        val request = server.requests.single()
        assertEquals(GitHubReleases.LATEST_URL, request.url)
        assertEquals("Essage", request.headers["User-Agent"])
        assertEquals(setOf("User-Agent", "Accept", "X-GitHub-Api-Version"), request.headers.keys)
    }

    @Test
    fun anUnchangedReleaseIsNotModified() {
        val server = FakeGitHub { FakeResponse(304) }
        assertEquals(GitHubReleases.Latest.NotModified, server.releases.latest(etag = "W/\"abc\""))
        assertEquals("W/\"abc\"", server.requests.single().headers["If-None-Match"])
    }

    @Test
    fun rateLimitSaysWhenItResets() = failsWith(UpdateError.RateLimited(1_800_003_600_000L)) {
        FakeGitHub { FakeResponse(403, mapOf("X-RateLimit-Remaining" to "0", "X-RateLimit-Reset" to "1800003600")) }.releases.latest(null)
    }

    @Test
    fun tooManyRequestsUsesRetryAfter() = failsWith(UpdateError.RateLimited(FakeGitHub.NOW + 120_000)) {
        FakeGitHub { FakeResponse(429, mapOf("Retry-After" to "120")) }.releases.latest(null)
    }

    @Test
    fun aForbiddenAnswerWithRequestsLeftIsAnHttpError() = failsWith(UpdateError.Http(403)) {
        FakeGitHub { FakeResponse(403, mapOf("X-RateLimit-Remaining" to "41")) }.releases.latest(null)
    }

    @Test
    fun serverErrorsAreHttpErrors() = failsWith(UpdateError.Http(502)) {
        FakeGitHub { FakeResponse(502) }.releases.latest(null)
    }

    @Test
    fun aHugeAnswerIsRefused() = failsWith(UpdateError.BadRelease) {
        FakeGitHub { FakeResponse(200, body = ByteArray(1024 * 1024)) }.releases.latest(null)
    }

    @Test
    fun redirectsAreFollowedOverHttps() {
        val server = FakeGitHub { request ->
            if (request.url == apkUrl) FakeResponse(302, mapOf("Location" to cdnUrl)) else FakeResponse(200, body = payload)
        }
        val part = temp.newFile("a.apk.part").also { it.delete() }
        runBlocking { server.releases.download(apkUrl, part, payload.size.toLong()) {} }
        assertArrayEquals(payload, part.readBytes())
        assertEquals(listOf(apkUrl, cdnUrl), server.requests.map { it.url })
        // The download host gets no GitHub API headers.
        assertFalse("Accept" in server.requests[1].headers)
    }

    @Test
    fun aRedirectToPlainHttpIsRefused() = failsWith(UpdateError.BadRelease) {
        val server = FakeGitHub { FakeResponse(302, mapOf("Location" to "http://objects.example-cdn.com/essage.apk")) }
        server.releases.download(apkUrl, temp.newFile("b.apk.part"), payload.size.toLong()) {}
    }

    @Test
    fun endlessRedirectsStop() = failsWith(UpdateError.Http(302)) {
        val server = FakeGitHub { FakeResponse(302, mapOf("Location" to apkUrl)) }
        server.releases.text(apkUrl)
    }

    @Test
    fun aDroppedDownloadIsOfflineAndKeepsWhatArrived() {
        val part = temp.newFile("c.apk.part").also { it.delete() }
        val server = FakeGitHub { FakeResponse(200, body = payload, dropAfter = 100_000) }
        failsWith(UpdateError.Offline) { server.releases.download(apkUrl, part, payload.size.toLong()) {} }
        assertEquals(100_000L, part.length())
    }

    @Test
    fun aDroppedDownloadResumesWithARange() {
        val part = temp.newFile("d.apk.part")
        part.writeBytes(payload.copyOfRange(0, 100_000))
        val server = FakeGitHub { request ->
            assertEquals("bytes=100000-", request.headers["Range"])
            FakeResponse(206, mapOf("Content-Range" to "bytes 100000-299999/300000"), payload.copyOfRange(100_000, payload.size))
        }
        val progress = mutableListOf<Long>()
        runBlocking { server.releases.download(apkUrl, part, payload.size.toLong()) { progress += it } }
        assertArrayEquals(payload, part.readBytes())
        assertEquals(100_000L, progress.first())
        assertEquals(300_000L, progress.last())
    }

    @Test
    fun aServerIgnoringTheRangeStartsOver() {
        val part = temp.newFile("e.apk.part")
        part.writeBytes(ByteArray(50_000) { 7 })
        val server = FakeGitHub { FakeResponse(200, body = payload) }
        runBlocking { server.releases.download(apkUrl, part, payload.size.toLong()) {} }
        assertArrayEquals(payload, part.readBytes())
    }

    @Test
    fun aRangeThatNoLongerFitsStartsOver() {
        val part = temp.newFile("f.apk.part")
        part.writeBytes(ByteArray(50_000) { 7 })
        val server = FakeGitHub { request ->
            if (request.headers["Range"] != null) FakeResponse(416) else FakeResponse(200, body = payload)
        }
        runBlocking { server.releases.download(apkUrl, part, payload.size.toLong()) {} }
        assertArrayEquals(payload, part.readBytes())
        assertEquals(2, server.requests.size)
    }

    @Test
    fun moreBytesThanTheReleaseListsIsCorrupt() = failsWith(UpdateError.Corrupt) {
        val server = FakeGitHub { FakeResponse(200, body = payload) }
        server.releases.download(apkUrl, temp.newFile("g.apk.part").also { it.delete() }, payload.size - 1L) {}
    }

    /** A server that closes early is a dropped connection: what arrived is kept to resume from. */
    @Test
    fun aDownloadEndingEarlyIsOfflineAndKeepsWhatArrived() {
        val part = temp.newFile("h.apk.part").also { it.delete() }
        val server = FakeGitHub { FakeResponse(200, body = payload) }
        failsWith(UpdateError.Offline) { server.releases.download(apkUrl, part, payload.size + 1L) {} }
        assertEquals(payload.size.toLong(), part.length())
    }

    @Test
    fun githubsSecondaryLimitIsARateLimit() = failsWith(UpdateError.RateLimited(FakeGitHub.NOW + 60_000)) {
        FakeGitHub { FakeResponse(403, mapOf("X-RateLimit-Remaining" to "37", "Retry-After" to "60")) }.releases.latest(null)
    }

    @Test
    fun aBrokenRedirectIsABadRelease() = failsWith(UpdateError.BadRelease) {
        FakeGitHub { FakeResponse(302, mapOf("Location" to "https://[broken")) }.releases.text(apkUrl)
    }

    @Test
    fun contentRangeIsRead() {
        assertEquals(100L, GitHubReleases.contentRangeStart("bytes 100-999/1000"))
        assertEquals(0L, GitHubReleases.contentRangeStart("bytes 0-9/*"))
        assertNull(GitHubReleases.contentRangeStart("nonsense"))
        assertNull(GitHubReleases.contentRangeStart(null))
    }

    @Test
    fun aMissingHostIsOffline() {
        val error = GitHubReleases.classify(java.net.UnknownHostException("api.github.com")).error
        assertEquals(UpdateError.Offline, error)
        assertTrue(GitHubReleases.classify(java.io.IOException("write failed: ENOSPC (No space left on device)"), writing = true).error == UpdateError.NoSpace)
    }
}
