package com.essage.core.mms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EncodeTest {

    @Test fun notifyRespIndBytes() {
        val enc = MmsPdu.encode(NotifyRespInd("tx1", MmsStatus.RETRIEVED))
        assertArrayEquals(
            bytes(
                0x8C, 0x83, //         m-notifyresp-ind
                0x98, "tx1", 0x00, //  Transaction-Id
                0x8D, 0x92, //         version 1.2
                0x95, 0x81, //         X-Mms-Status: Retrieved
                0x91, 0x80, //         X-Mms-Report-Allowed: Yes
            ),
            enc,
        )
        assertEquals(NotifyRespInd("tx1", MmsStatus.RETRIEVED), MmsPdu.parse(enc))
    }

    @Test fun notifyRespIndDeferredNoReport() {
        val pdu = NotifyRespInd("tx2", MmsStatus.DEFERRED, reportAllowed = false, mmsVersion = MmsVersion.V1_0)
        val enc = MmsPdu.encode(pdu)
        assertArrayEquals(bytes(0x8C, 0x83, 0x98, "tx2", 0x00, 0x8D, 0x90, 0x95, 0x83, 0x91, 0x81), enc)
        assertEquals(pdu, MmsPdu.parse(enc))
    }

    @Test fun acknowledgeIndBytes() {
        val enc = MmsPdu.encode(AcknowledgeInd("tx1"))
        assertArrayEquals(bytes(0x8C, 0x85, 0x98, "tx1", 0x00, 0x8D, 0x92, 0x91, 0x80), enc)
        assertEquals(AcknowledgeInd("tx1"), MmsPdu.parse(enc))
        val noReport = AcknowledgeInd("tx1", reportAllowed = false, mmsVersion = MmsVersion.V1_3)
        assertEquals(noReport, MmsPdu.parse(MmsPdu.encode(noReport)))
    }

    @Test fun readRecIndBytes() {
        val pdu = ReadRecInd("mid", listOf("+15550100"), ReadStatus.READ, dateSeconds = 1_600_000_000L)
        assertArrayEquals(
            bytes(
                0x8C, 0x87, //                         m-read-rec-ind
                0x8D, 0x92, //                         version (no transaction id for read-rec)
                0x8B, "mid", 0x00, //                  Message-ID
                0x97, "+15550100/TYPE=PLMN", 0x00, //  To
                0x89, 0x01, 0x81, //                   From: insert-address-token
                0x85, 0x04, 0x5F, 0x5E, 0x10, 0x00, // Date
                0x9B, 0x80, //                         X-Mms-Read-Status: Read
            ),
            MmsPdu.encode(pdu),
        )
        assertEquals(pdu, MmsPdu.parse(MmsPdu.encode(pdu)))
    }

    @Test fun encodeRejectsUnsupportedTypes() {
        assertThrows(IllegalArgumentException::class.java) { MmsPdu.encode(SendConf("t", ResponseStatus.OK, null, null)) }
        assertThrows(IllegalArgumentException::class.java) {
            MmsPdu.encode(DeliveryInd(null, emptyList(), null, MmsStatus.RETRIEVED))
        }
        assertThrows(IllegalArgumentException::class.java) {
            MmsPdu.encode(SendReq("t", to = emptyList(), parts = listOf(MmsPart("text/plain", byteArrayOf(1)))))
        }
    }

    private val jpeg = ByteArray(3000) { (it * 31 + 7).toByte() } // > 127 octets: multi-octet uintvars

    private fun sampleParts(): List<MmsPart> {
        val media = Smil.withLocations(
            listOf(
                MmsPart("image/jpeg", jpeg, fileName = "IMG_0001.jpg"),
                MmsPart("text/plain", "Hi there, ünïcödé 👋".toByteArray(), charset = MibCharsets.UTF_8),
            ),
        )
        return listOf(Smil.build(media)) + media
    }

    @Test fun sendReqRoundTrip() {
        val req = SendReq(
            transactionId = "T0000018a2b",
            to = listOf("+15550100", "+15550101", "alice@example.com"),
            cc = listOf("bob@example.org"),
            bcc = listOf("+447700900123"),
            subject = "Grüße 🎉",
            dateSeconds = 1_700_000_000L,
            expirySeconds = 7 * 24 * 3600L,
            deliveryReport = true,
            readReport = false,
            parts = sampleParts(),
        )
        val enc = MmsPdu.encode(req)
        val back = MmsPdu.parse(enc) as SendReq
        assertEquals(req, back)
        // Header prelude order is mandated: type, transaction id, version.
        assertArrayEquals(bytes(0x8C, 0x80, 0x98, "T0000018a2b", 0x00, 0x8D, 0x92), enc.copyOf(17))
        // From is insert-address-token.
        assertTrue(enc.indexOf(bytes(0x89, 0x01, 0x81)) > 0)
        // Recipients carry /TYPE=PLMN, emails are untouched.
        assertTrue(enc.indexOf(bytes(0x97, "+15550100/TYPE=PLMN", 0x00)) > 0)
        assertTrue(enc.indexOf(bytes(0x97, "alice@example.com", 0x00)) > 0)
        // Subject is UTF-8 Encoded-string-value with charset 106.
        val subj = "Grüße 🎉".toByteArray()
        assertTrue(enc.indexOf(bytes(0x96, subj.size + 2, 0xEA, subj, 0x00)) > 0)
        // Relative expiry.
        assertTrue(enc.indexOf(bytes(0x88, 0x05, 0x81, 0x03, 0x09, 0x3A, 0x80)) > 0)
        // multipart/related with start=<smil> and type=application/smil.
        assertTrue(enc.indexOf(bytes(0x84, 0x1B, 0xB3, 0x8A, "<smil>", 0x00, 0x89, "application/smil", 0x00, 0x03)) > 0)
    }

    @Test fun sendReqSmilIsMovedFirstAndGetsContentId() {
        val text = MmsPart("text/plain", "x".toByteArray(), contentLocation = "text000.txt", contentId = "text000")
        val smil = Smil.build(listOf(text)).copy(contentId = null)
        val req = SendReq("t", to = listOf("5550100"), parts = listOf(text, smil))
        val back = MmsPdu.parse(MmsPdu.encode(req)) as SendReq
        assertEquals(listOf("application/smil", "text/plain"), back.parts.map { it.contentType })
        assertEquals("smil", back.parts[0].contentId)
    }

    @Test fun sendReqWithoutSmilIsMixed() {
        val req = SendReq(
            "t1",
            to = listOf("+15550100"),
            parts = listOf(MmsPart("text/plain", "plain".toByteArray(), charset = 106)),
            messageClass = "advertisement",
            mmsVersion = MmsVersion.V1_3,
        )
        val enc = MmsPdu.encode(req)
        assertTrue(enc.indexOf(bytes(0x84, 0xA3, 0x01)) > 0) // multipart.mixed constrained, 1 entry
        assertTrue(enc.indexOf(bytes(0x8A, 0x81)) > 0)
        assertEquals(req, MmsPdu.parse(enc))
    }

    @Test fun sendReqCustomClassAndAsciiSubject() {
        val req = SendReq(
            "t1",
            to = listOf("+15550100"),
            subject = "Plain",
            messageClass = "x-custom",
            parts = listOf(MmsPart("application/vnd.custom+json", "{}".toByteArray(), name = "data.json")),
        )
        val enc = MmsPdu.encode(req)
        assertTrue(enc.indexOf(bytes(0x96, "Plain", 0x00)) > 0)
        assertEquals(req, MmsPdu.parse(enc))
    }

    @Test fun sendReqLargePartCount() {
        val parts = (0 until 200).map { MmsPart("text/plain", "part $it".toByteArray(), charset = 106, contentLocation = "t$it.txt") }
        val req = SendReq("t", to = listOf("+1"), parts = parts)
        assertEquals(req, MmsPdu.parse(MmsPdu.encode(req)))
    }

    private fun ByteArray.indexOf(needle: ByteArray): Int {
        outer@ for (i in 0..size - needle.size) {
            for (j in needle.indices) if (this[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
}
