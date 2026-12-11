package com.essage.app.brands

import android.app.Application
import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Business names from download to lookup, against a fake GitHub with made-up businesses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class BrandsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pack = FakeBrandPack()
    private var on = true
    private var persian = false
    private var clock = 1_800_000_000_000L
    private val changes = AtomicInteger()

    private fun brands(publicKey: String = pack.publicKey) = Brands(
        context = context,
        scope = scope,
        enabled = { on },
        persian = { persian },
        onChange = { changes.incrementAndGet() },
        github = pack.github.releases,
        publicKey = publicKey,
        now = { clock },
    )

    private fun Job.finish() = runBlocking { join() }

    private fun Brands.foreground() {
        maybeCheckInBackground()
        runBlocking { scope.coroutineContext[Job]!!.children.forEach { it.join() } }
    }

    private val folder get() = File(context.noBackupFilesDir, "brands")

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun turnedOnItDownloadsAndNamesSenders() {
        pack.publish(1)
        val brands = brands()
        brands.onEnabledChanged().finish()
        val bank = brands.find("+98700012")!!
        assertEquals("Example Bank", bank.name)
        assertEquals(0xFF202124.toInt(), bank.darkArgb)
        assertTrue(File(bank.logoPath!!).isFile)
        assertEquals(bank, brands.find("Example Bank"))
        assertEquals(bank, brands.loaded("example-bank"))
        assertNull(brands.find("4321")!!.logoPath)
        assertNull(brands.find("+989120000000"))
        // The business without a number can't be recognised, so it isn't counted.
        assertEquals(2, brands.ui.value.known)
        assertEquals(clock, brands.ui.value.updatedAt)
        assertFalse(brands.ui.value.loading)
        assertTrue(changes.get() >= 1)
    }

    @Test
    fun offItNeverAsksGitHubAndNamesNobody() {
        pack.publish(1)
        on = false
        val brands = brands()
        brands.foreground()
        brands.onEnabledChanged().finish()
        brands.retry().finish()
        assertEquals(0, pack.github.requests.size)
        assertNull(brands.find("700012"))

        on = true
        brands.onEnabledChanged().finish()
        assertNotNull(brands.find("700012"))
        on = false
        assertNull(brands.find("700012"))
        assertNull(brands.loaded("example-bank"))
    }

    @Test
    fun namesFollowTheLanguage() {
        pack.publish(1)
        val brands = brands()
        brands.onEnabledChanged().finish()
        persian = true
        assertEquals("بانک نمونه", brands.find("700012")!!.name)
    }

    @Test
    fun theListOutlivesTheProcessAndIsCheckedWeekly() {
        pack.publish(1)
        brands().onEnabledChanged().finish()
        val asked = pack.github.requests.size

        val again = brands()
        assertEquals("Example Bank", again.find("700012")!!.name)
        again.foreground()
        assertEquals(asked, pack.github.requests.size)

        clock += 8L * 24 * 60 * 60 * 1000
        pack.publish(2, FakeBrandPack.zip(FakeBrandPack.list(FakeBrandPack.brand("sample-shop", "Sample Shop", "فروشگاه نمونه", logo = false, "700012"))))
        again.foreground()
        assertEquals("Sample Shop", again.find("700012")!!.name)
        assertEquals(listOf("v2"), folder.list()!!.toList())
    }

    /** An old list, however genuine, can't bring back a number that was taken out. */
    @Test
    fun anOlderListIsNeverTaken() {
        pack.publish(2)
        val brands = brands()
        brands.onEnabledChanged().finish()
        pack.publish(1, FakeBrandPack.zip(FakeBrandPack.list(FakeBrandPack.brand("old", "Old Name", "قدیمی", logo = false, "700012"))))
        brands.retry().finish()
        assertEquals("Example Bank", brands.find("700012")!!.name)
        assertNull(brands.ui.value.error)
    }

    @Test
    fun aListSignedByAnotherKeyIsRefused() {
        pack.publish(1)
        val brands = brands(publicKey = BrandManifest.PUBLIC_KEY)
        brands.onEnabledChanged().finish()
        assertEquals(BrandsError.BadList, brands.ui.value.error)
        assertNull(brands.find("700012"))
        // Refused before the list itself is asked for.
        assertEquals(1, pack.github.requests.size)
    }

    @Test
    fun aChangedManifestOrZipIsRefused() {
        val other = """{"format":1,"version":9,"size":10,"sha256":"${"0".repeat(64)}"}"""
        pack.publish(1, signed = other)
        val brands = brands()
        brands.onEnabledChanged().finish()
        assertEquals(BrandsError.BadList, brands.ui.value.error)

        pack.publish(1, sha256 = "0".repeat(64))
        brands.retry().finish()
        assertEquals(BrandsError.BadList, brands.ui.value.error)
        assertNull(brands.find("700012"))
        assertEquals(emptyList<String>(), folder.list()!!.toList())
    }

    @Test
    fun offlineSaysSoAndTriesAgain() {
        pack.publish(1)
        pack.online = false
        val brands = brands()
        brands.onEnabledChanged().finish()
        assertEquals(BrandsError.Offline, brands.ui.value.error)
        pack.online = true
        brands.retry().finish()
        assertNull(brands.ui.value.error)
        assertNotNull(brands.find("700012"))
    }

    /** With a list already here, a check that fails by itself doesn't bother anyone. */
    @Test
    fun aFailedBackgroundCheckIsQuiet() {
        pack.publish(1)
        val brands = brands()
        brands.onEnabledChanged().finish()
        pack.online = false
        clock += 8L * 24 * 60 * 60 * 1000
        brands.foreground()
        assertNull(brands.ui.value.error)
        assertNotNull(brands.find("700012"))
    }

    @Test
    fun oneSenderCanShowItsNumber() {
        pack.publish(1)
        val brands = brands()
        brands.onEnabledChanged().finish()
        assertNull(brands.hiddenFor("700012"))
        brands.setHidden("+98700012", true)
        assertNull(brands.find("700012"))
        assertEquals("Example Bank", brands.hiddenFor("0098700012")!!.name)
        // The same business under its other sender keeps its name, and the choice is remembered.
        assertNotNull(brands.find("Example Bank"))
        assertNull(brands().find("700012"))
        brands.setHidden("700012", false)
        assertNotNull(brands.find("700012"))
    }

    @Test
    fun theZipCanOnlyHoldTheListAndLogos() {
        val dir = Files.createTempDirectory("brands").toFile()
        listOf("../evil.webp", "logos/../../evil.webp", "/etc/evil", "logos/a/b.webp", "logos/UPPER.webp", "extra.txt").forEach { name ->
            val zip = File(dir, "bad.zip").apply { writeBytes(FakeBrandPack.zip(FakeBrandPack.LIST, name to byteArrayOf(1))) }
            assertThrows(name, BadBrandPackException::class.java) { BrandZip.unpack(zip, File(dir, "out")) }
        }
        val large = File(dir, "large.zip").apply { writeBytes(FakeBrandPack.zip(FakeBrandPack.LIST, "logos/a.webp" to ByteArray(300 * 1024))) }
        assertThrows(BadBrandPackException::class.java) { BrandZip.unpack(large, File(dir, "out")) }
        assertFalse(File(dir, "evil.webp").exists())
    }

    @Test
    fun aBadBusinessIsLeftOutAndABadListRefused() {
        val dir = Files.createTempDirectory("brands").toFile()
        val good = FakeBrandPack.brand("sample-shop", "Sample Shop", "", logo = false, "4321")
        val list = FakeBrandPack.list(
            FakeBrandPack.brand("../up", "Bad", "بد", logo = true, "1"),
            FakeBrandPack.brand("no-color", "Bad", "بد", logo = false, "2").put("light", "red"),
            good,
        )
        val parsed = BrandPack.parse(list, dir)
        assertEquals(listOf("sample-shop"), parsed.brands.map { it.id })
        assertEquals("Sample Shop", parsed.brands.single().fa)
        assertThrows(org.json.JSONException::class.java) { BrandPack.parse("""{"format":2,"brands":[]}""", dir) }
    }
}
