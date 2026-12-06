package com.essage.app.attachments

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VideoCaptureTest {

    @Test
    fun emptyMessageGetsNinetyPercentOfTheFreeRoomAndAMatchingDuration() {
        val limit = VideoLimit.forRoom(maxMessageBytes = 300 * 1024L, attachedBytes = 0L)!!
        val free = 300 * 1024L - 8 * 1024L
        assertEquals(free - free / 10, limit.sizeBytes)
        assertEquals(8, limit.durationSeconds)
    }

    @Test
    fun otherAttachmentsTakeRoomFirst() {
        val roomy = VideoLimit.forRoom(300 * 1024L, 0L)!!
        val shared = VideoLimit.forRoom(300 * 1024L, 150 * 1024L)!!
        assertTrue(shared.sizeBytes < roomy.sizeBytes)
        assertTrue(shared.durationSeconds < roomy.durationSeconds)
    }

    @Test
    fun noRoomMeansNoLimit() {
        assertNull(VideoLimit.forRoom(300 * 1024L, 290 * 1024L))
        assertNull(VideoLimit.forRoom(300 * 1024L, 400 * 1024L))
    }

    @Test
    fun aHugeLimitStillCapsTheDuration() {
        assertEquals(60, VideoLimit.forRoom(100L * 1024 * 1024, 0L)!!.durationSeconds)
    }

    @Test
    fun theCameraIsToldTheLimitsAndLowQuality() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val output = Uri.parse("content://com.essage.app.files/captures/x/VID.mp4")
        val intent = CaptureLimitedVideo().createIntent(context, CaptureLimitedVideo.Request(output, VideoLimit(200_000L, 6)))
        assertEquals(MediaStore.ACTION_VIDEO_CAPTURE, intent.action)
        assertEquals(200_000L, intent.getLongExtra(MediaStore.EXTRA_SIZE_LIMIT, -1L))
        assertEquals(6, intent.getIntExtra(MediaStore.EXTRA_DURATION_LIMIT, -1))
        assertEquals(0, intent.getIntExtra(MediaStore.EXTRA_VIDEO_QUALITY, -1))
        assertNotNull(intent.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java))
        assertTrue(intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }

    @Test
    fun onlyOkMeansRecorded() {
        val contract = CaptureLimitedVideo()
        assertTrue(contract.parseResult(Activity.RESULT_OK, null))
        assertFalse(contract.parseResult(Activity.RESULT_CANCELED, null))
    }
}
