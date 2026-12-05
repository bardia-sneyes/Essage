package com.essage.core.otp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OtpDetectorTest {

    /** The code as it appears in the body, with separators dropped and digits normalised. */
    private fun visible(body: String, m: OtpMatch): String =
        OtpDetector.normalize(body.substring(m.start, m.end)).filter { it.isLetterOrDigit() }.uppercase()

    @Test
    fun corpusSizes() {
        assertTrue("need >= 150 OTP texts", OtpCorpus.positives.size >= 150)
        assertTrue("need >= 80 non-OTP texts", OtpCorpus.negatives.size >= 80)
    }

    @Test
    fun otpTextsYieldExpectedCode() {
        val failures = OtpCorpus.positives.mapNotNull { (body, expected) ->
            val m = OtpDetector.detect(body)
            when {
                m == null -> "null      <- $body"
                m.code != expected -> "got ${m.code} (${"%.2f".format(m.confidence)}) want $expected <- $body"
                m.confidence < OtpDetector.POPUP_THRESHOLD -> "low ${"%.2f".format(m.confidence)} <- $body"
                visible(body, m) != expected.uppercase() -> "bad span ${m.start}..${m.end} <- $body"
                else -> null
            }
        }
        if (failures.isNotEmpty()) {
            fail("${failures.size}/${OtpCorpus.positives.size} OTP texts failed:\n" + failures.joinToString("\n"))
        }
    }

    @Test
    fun nonOtpTextsStayBelowThreshold() {
        val failures = OtpCorpus.negatives.mapNotNull { body ->
            val m = OtpDetector.detect(body)
            if (m != null && m.confidence >= OtpDetector.POPUP_THRESHOLD) {
                "${m.code} (${"%.2f".format(m.confidence)}) <- $body"
            } else {
                null
            }
        }
        if (failures.isNotEmpty()) {
            fail("${failures.size}/${OtpCorpus.negatives.size} non-OTP texts popped:\n" + failures.joinToString("\n"))
        }
    }

    @Test
    fun persianDigitsAreNormalisedButSpanPointsIntoOriginal() {
        val body = "رمز پویا: ۴۸۲۹۱۳"
        val m = OtpDetector.detect(body)!!
        assertEquals("482913", m.code)
        assertEquals("۴۸۲۹۱۳", body.substring(m.start, m.end))
    }

    @Test
    fun arabicIndicDigits() {
        val body = "رمز التحقق: ٤٨٢٩١٣"
        val m = OtpDetector.detect(body)!!
        assertEquals("482913", m.code)
        assertEquals("٤٨٢٩١٣", body.substring(m.start, m.end))
    }

    @Test
    fun groupedCodeIsJoinedAndSpanCoversBothGroups() {
        val body = "Your WhatsApp code: 482-913"
        val m = OtpDetector.detect(body)!!
        assertEquals("482913", m.code)
        assertEquals("482-913", body.substring(m.start, m.end))
    }

    @Test
    fun googleStylePrefixIsDropped() {
        val m = OtpDetector.detect("G-123456 is your Google verification code.")!!
        assertEquals("123456", m.code)
    }

    @Test
    fun codeWinsOverAmountInSameText() {
        val m = OtpDetector.detect("Use 482913 to approve the payment of $1,250.00")!!
        assertEquals("482913", m.code)
        assertTrue(m.confidence >= OtpDetector.POPUP_THRESHOLD)
    }

    @Test
    fun alnumCodeNeedsKeyword() {
        assertNotNull(OtpDetector.detect("Your verification code is AB12CD"))
        val m = OtpDetector.detect("Meet me at AB12CD tomorrow")
        assertTrue(m == null || m.confidence < OtpDetector.POPUP_THRESHOLD)
    }

    @Test
    fun codeGluedToNextSentenceIsNotAUrl() {
        val m = OtpDetector.detect("Your code is 123456.Use it within 5 minutes")!!
        assertEquals("123456", m.code)
        assertTrue(m.confidence >= OtpDetector.POPUP_THRESHOLD)
    }

    @Test
    fun realUrlStillHidesDigitsInsideIt() {
        val m = OtpDetector.detect("Your code is 482913. Open shop2024.com/r/123456 now")!!
        assertEquals("482913", m.code)
    }

    @Test
    fun fourDigitCodeAfterFromIsNotAYear() {
        val m = OtpDetector.detect("Verification code from Uber: 2031")!!
        assertEquals("2031", m.code)
        assertTrue(m.confidence >= OtpDetector.POPUP_THRESHOLD)
    }

    @Test
    fun yearsInOrdinaryTextsAreNotCodes() {
        // Code auto-delete acts on these, so a year must never read as a code.
        listOf(
            "See you in 2025",
            "Moved here in 1998, call me",
            "Invoice from 2023 attached",
            "Room 2031 on 4th floor",
            "Born on 1987, still young",
            "The report of 2024 is ready",
            "Payment due by 2026",
            "Happy new year 2027!",
        ).forEach { body -> assertNull(body, OtpDetector.detect(body)) }
    }

    @Test
    fun emptyAndTinyInputs() {
        assertNull(OtpDetector.detect(""))
        assertNull(OtpDetector.detect("ok"))
        assertNull(OtpDetector.detect("no numbers here at all, just words"))
    }

    @Test
    fun confidenceIsWithinBounds() {
        (OtpCorpus.positives.map { it.first } + OtpCorpus.negatives).forEach { body ->
            OtpDetector.detect(body, sender = "EXAMPLE")?.let {
                assertTrue(it.confidence in 0f..1f)
                assertTrue(it.start in 0..it.end && it.end <= body.length)
            }
        }
    }
}
