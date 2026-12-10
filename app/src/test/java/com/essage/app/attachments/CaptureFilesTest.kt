package com.essage.app.attachments

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Voice notes, camera shots and contact cards are handed out as content:// URIs through the
 * app's FileProvider. In a fresh process nothing has asked the provider for a file yet, so the
 * static lookup reads its paths from the manifest; without them, lifting the finger off the mic
 * crashed the app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class CaptureFilesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    /** One test: the provider keeps its paths in a static cache, which would outlive a test's own cache folder. */
    @Test
    fun voiceNotesAndCameraShotsGetContentUrisInAFreshProcess() {
        val file = CaptureFiles.newFile(context, "Voice_1.amr").apply { writeBytes(ByteArray(16)) }
        val uri = CaptureFiles.uriFor(context, file)
        assertEquals("content", uri.scheme)
        assertEquals(context.packageName + ".files", uri.authority)
        assertTrue(uri.path!!.endsWith("/Voice_1.amr"))
        assertEquals("content", CaptureFiles.newCaptureUri(context, video = false).scheme)
    }
}
