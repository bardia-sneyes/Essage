package com.essage.app.attachments

import com.essage.core.telephony.AttachmentCheck
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentTextsTest {

    @Test
    fun fileKindPrefersTheExtension() {
        assertEquals("PDF", fileKind("Lease.pdf", "application/octet-stream"))
        assertEquals("DOCX", fileKind("notes.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
        assertEquals("PDF", fileKind(null, "application/pdf"))
        assertEquals("File", fileKind("README", "application/octet-stream"))
        assertEquals("Text", fileKind(null, "text/plain; charset=utf-8"))
    }

    @Test
    fun clockRoundsToSeconds() {
        assertEquals("0:00", clock(0))
        assertEquals("0:07", clock(7_400))
        assertEquals("1:42", clock(101_600))
    }

    @Test
    fun waveformIsStableAndInRange() {
        val a = waveform("content://mms/part/12", 30)
        assertEquals(a, waveform("content://mms/part/12", 30))
        assertEquals(30, a.size)
        a.forEach { assert(it in 0f..1f) }
    }

    @Test
    fun tooLargeMessageNamesTheFileAndTheRoom() {
        assertEquals(
            "Lease.pdf is 4.0 MB, too large for MMS. Up to 292 KB fits.",
            AttachmentController.tooLargeMessage("Lease.pdf", AttachmentCheck.TooLarge(4L * 1024 * 1024, 292L * 1024)),
        )
        assertEquals(
            "This file doesn't fit: this message is already at the carrier's size limit",
            AttachmentController.tooLargeMessage(null, AttachmentCheck.TooLarge(10, 0)),
        )
    }
}
