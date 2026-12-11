package com.essage.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkVerifierTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val release = ApkVerifier.RELEASE_CERT_SHA256
    private val someoneElse = "0".repeat(64)
    private val installed = ApkVerifier.Identity("com.essage", 1012, listOf(release))
    private val update = ApkVerifier.Identity("com.essage", 1013, listOf(release))

    /** As `apksigner verify --print-certs` prints it for the 0.0.2 release; a changed pin must change this too. */
    @Test
    fun theReleaseCertificateIsPinnedInFull() {
        assertEquals("5813b63f701366615e23db39567f113e39dac3de33e71d2534bf128d2bf7aa78", release)
    }

    @Test
    fun onlyTheReleaseAppSignedWithTheReleaseKeyCanUpdate() {
        assertEquals(UpdateSupport.Supported, ApkVerifier.support(installed))
        assertEquals(UpdateSupport.TestBuild, ApkVerifier.support(installed.copy(packageName = "com.essage.debug")))
        assertEquals(UpdateSupport.OtherKey, ApkVerifier.support(installed.copy(certSha256 = listOf(someoneElse))))
        assertEquals(UpdateSupport.OtherKey, ApkVerifier.support(installed.copy(certSha256 = emptyList())))
    }

    @Test
    fun aGenuineNewerReleaseMayReplace() {
        assertTrue(ApkVerifier.mayReplace(update, installed, expectedVersionCode = 1013))
    }

    @Test
    fun anythingElseMayNot() {
        assertFalse("other package", ApkVerifier.mayReplace(update.copy(packageName = "com.example.evil"), installed, 1013))
        assertFalse("other key", ApkVerifier.mayReplace(update.copy(certSha256 = listOf(someoneElse)), installed, 1013))
        assertFalse("extra signer", ApkVerifier.mayReplace(update.copy(certSha256 = listOf(release, someoneElse)), installed, 1013))
        assertFalse("unsigned", ApkVerifier.mayReplace(update.copy(certSha256 = emptyList()), installed, 1013))
        assertFalse("not what the release named", ApkVerifier.mayReplace(update, installed, 1014))
        assertFalse("same version", ApkVerifier.mayReplace(update.copy(versionCode = 1012), installed, 1012))
        assertFalse("older", ApkVerifier.mayReplace(update.copy(versionCode = 1000), installed, 1000))
        assertFalse("installed copy has another key", ApkVerifier.mayReplace(update, installed.copy(certSha256 = listOf(someoneElse)), 1013))
        assertFalse("installed is a test build", ApkVerifier.mayReplace(update, installed.copy(packageName = "com.essage.debug"), 1013))
    }

    @Test
    fun sha256OfAFile() {
        val file = temp.newFile("x.bin").apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ApkVerifier.sha256(file))
    }
}
