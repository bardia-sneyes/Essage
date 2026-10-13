package com.essage.app.attachments

import com.essage.app.R
import com.essage.core.telephony.AttachmentCheck
import org.junit.Assert.assertEquals
import org.junit.Test

class AttachmentTextsTest {

    @Test
    fun fileKindPrefersTheExtension() {
        assertEquals("PDF", fileKind("Lease.pdf", "application/octet-stream", "File", "Text"))
        assertEquals("DOCX", fileKind("notes.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "File", "Text"))
        assertEquals("PDF", fileKind(null, "application/pdf", "File", "Text"))
        assertEquals("File", fileKind("README", "application/octet-stream", "File", "Text"))
        assertEquals("Text", fileKind(null, "text/plain; charset=utf-8", "File", "Text"))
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

    /** The English strings_media.xml texts, standing in for a Context's getString. */
    private val english: (Int, Array<out Any>) -> String = { id, args ->
        when (id) {
            R.string.media_this_file -> "This file"
            R.string.media_file_no_room -> "%1\$s doesn't fit: this message is already at the carrier's size limit"
            R.string.media_file_too_large -> "%1\$s is %2\$s, too large for MMS. Up to %3\$s fits."
            else -> error("Unexpected string $id")
        }.format(*args)
    }

    @Test
    fun tooLargeMessageNamesTheFileAndTheRoom() {
        assertEquals(
            "Lease.pdf is 4.0 MB, too large for MMS. Up to 292 KB fits.",
            AttachmentController.tooLargeMessage("Lease.pdf", AttachmentCheck.TooLarge(4L * 1024 * 1024, 292L * 1024), english),
        )
        assertEquals(
            "This file doesn't fit: this message is already at the carrier's size limit",
            AttachmentController.tooLargeMessage(null, AttachmentCheck.TooLarge(10, 0), english),
        )
    }
}
