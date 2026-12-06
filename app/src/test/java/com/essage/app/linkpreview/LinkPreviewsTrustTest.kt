package com.essage.app.linkpreview

import android.app.Application
import com.essage.app.settings.LinkPreviews as LinkPreviewsSetting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LinkPreviewsTrustTest {
    private val senders = object : LinkSenders {
        override suspend fun isSavedContact(address: String) = address == "+15550100" || address == "+15550199"

        override suspend fun isBlocked(address: String) = address == "+15550199"
    }

    private fun previews() = LinkPreviews(
        RuntimeEnvironment.getApplication(),
        { LinkPreviewsSetting.On },
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        senders,
    )

    @Test
    fun onlyContactsAndOwnMessagesLoadByThemselves() = runBlocking {
        val previews = previews()
        assertEquals(LinkTrust.Auto, previews.trust("+15550100", outgoing = false))
        assertEquals(LinkTrust.Auto, previews.trust("+15550123", outgoing = true))
        assertEquals(LinkTrust.Tap, previews.trust("+15550123", outgoing = false))
        assertEquals(LinkTrust.Tap, previews.trust(null, outgoing = false))
        assertEquals(LinkTrust.Tap, previews.trust("BANK-ALERT", outgoing = false))
    }

    @Test
    fun aBlockedSenderGetsNoCardEvenIfSaved() = runBlocking {
        assertEquals(LinkTrust.Never, previews().trust("+15550199", outgoing = false))
    }

    @Test
    fun aPageTheCacheDoesNotHoldIsNotFoundWithoutNetwork() = runBlocking {
        assertEquals(null, previews().cached("https://example.com/never-fetched"))
    }
}
