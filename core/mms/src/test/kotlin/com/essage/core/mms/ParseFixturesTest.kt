package com.essage.core.mms

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hand-built PDUs, octet by octet, following OMA-TS-MMS-ENC and WAP-230-WSP. */
class ParseFixturesTest {

    private val plmnFrom = "+15550100/TYPE=PLMN" // 19 octets

    /** A typical M-Notification.ind as pushed by an MMSC. */
    private val notificationInd = bytes(
        0x8C, 0x82, //                         X-Mms-Message-Type: m-notification-ind
        0x98, "T-123", 0x00, //                X-Mms-Transaction-Id: Text-string
        0x8D, 0x92, //                         X-Mms-MMS-Version: 1.2 (short-integer 0x12)
        0x89, 0x15, 0x80, plmnFrom, 0x00, //   From: Value-length 21, Address-present-token, Encoded-string
        0x96, 0x08, 0xEA, "H", 0xC3, 0xA9, "llo", 0x00, // Subject: Value-length 8, UTF-8(106), "Héllo"
        0x8A, 0x80, //                         X-Mms-Message-Class: personal
        0x8E, 0x02, 0x1F, 0x40, //             X-Mms-Message-Size: Long-integer 8000
        0x88, 0x05, 0x81, 0x03, 0x09, 0x3A, 0x80, // X-Mms-Expiry: Value-length 5, Relative-token, 604800 s
        0x83, "http://mmsc.example.com/m/abc", 0x00, // X-Mms-Content-Location: Text-string
    )

    @Test fun notificationInd() {
        val pdu = MmsPdu.parse(notificationInd) as NotificationInd
        assertEquals(
            NotificationInd(
                transactionId = "T-123",
                mmsVersion = MmsVersion.V1_2,
                from = "+15550100",
                subject = "Héllo",
                messageClass = "personal",
                messageSize = 8000,
                expirySeconds = 604800,
                contentLocation = "http://mmsc.example.com/m/abc",
                expiryAbsolute = false,
            ),
            pdu,
        )
    }

    @Test fun notificationIndAbsoluteExpiryHiddenSenderAndUnknownHeaders() {
        val pdu = bytes(
            0x8C, 0x82, //                     m-notification-ind
            0x98, "abc", 0x00, //              Transaction-Id
            0x8D, 0x93, //                     version 1.3
            0x89, 0x01, 0x81, //               From: Insert-address-token (sender hidden)
            0xA2, 0x80, //                     X-Mms-Store (0x22): yes - not modelled, short value
            0xB7, "com.example.app", 0x00, //  X-Mms-Applic-ID (0x37): text - skipped
            0xB4, 0x02, 0x81, 0x80, //         X-Mms-Recommended-Retrieval-Mode (0x34) in value-length form
            "X-Custom-Header", 0x00, "v", 0x00, // Application-header (Token-text + text value)
            0x8A, "x-carrier-class", 0x00, //  X-Mms-Message-Class as Token-text
            0x8E, 0x81, //               Message-Size as a short-integer (1) - lenient
            0x88, 0x06, 0x80, 0x04, 0x5F, 0x5E, 0x10, 0x00, // Expiry: Absolute-token, Date 1600000000
            0x83, "http://m/x", 0x00,
        )
        val n = MmsPdu.parse(pdu) as NotificationInd
        assertEquals("abc", n.transactionId)
        assertEquals(MmsVersion.V1_3, n.mmsVersion)
        assertNull(n.from)
        assertNull(n.subject)
        assertEquals("x-carrier-class", n.messageClass)
        assertEquals(1_600_000_000L, n.expirySeconds)
        assertTrue(n.expiryAbsolute)
        assertEquals("http://m/x", n.contentLocation)
    }

    @Test fun notificationIndMissingContentLocationIsAnError() {
        val pdu = bytes(0x8C, 0x82, 0x98, "a", 0x00, 0x8D, 0x92)
        assertThrows(MmsParseException::class.java) { MmsPdu.parse(pdu) }
    }

    /** M-Retrieve.conf: multipart/related with SMIL, UTF-8 text and a JPEG. */
    @Test fun retrieveConf() {
        val smil = "<smil><body><par><img src=\"image000.jpg\"/><text src=\"text000.txt\"/></par></body></smil>"
        val text = "Hello 👋"
        val jpeg = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, "JFIF", 0x00, 0xFF, 0xD9)

        val smilHeaders = bytes(
            0x13, "application/smil", 0x00, 0x81, 0xEA, // Content-Type general form: len 19, text media, charset=UTF-8
            0xC0, "\"<smil>", 0x00, //                    Content-ID (0x40): Quoted-string
            0x8E, "smil.xml", 0x00, //                    Content-Location (0x0E)
        )
        val textHeaders = bytes(
            0x03, 0x83, 0x81, 0xEA, //                    Content-Type: len 3, text/plain (0x03), charset UTF-8
            0x8E, "text000.txt", 0x00, //                 Content-Location
            0xC0, "<text000>", 0x00, //                   Content-ID as plain Text-string (seen in the wild)
        )
        val imageHeaders = bytes(
            0x9E, //                                      Content-Type: image/jpeg (0x1E), constrained form
            0x8E, "image000.jpg", 0x00, //                Content-Location
            0xAE, 0x0C, 0x81, 0x86, "photo.jpg", 0x00, // Content-Disposition: len 12, attachment, Filename
            0x8F, 0x03, 0x01, 0x02, 0x03, //              unknown well-known header (value-length) - skipped
            "X-Note", 0x00, "hi", 0x00, //                textual header - skipped
        )

        val pdu = bytes(
            0x8C, 0x84, //                     X-Mms-Message-Type: m-retrieve-conf
            0x98, "tx1", 0x00, //              X-Mms-Transaction-Id
            0x8D, 0x92, //                     X-Mms-MMS-Version 1.2
            0x8B, "msg-1@mmsc", 0x00, //       Message-ID
            0x85, 0x04, 0x5F, 0x5E, 0x10, 0x00, // Date: Long-integer 1600000000
            0x89, 0x15, 0x80, plmnFrom, 0x00, // From: address-present
            0x97, "+15550199/TYPE=PLMN", 0x00, // To
            0x97, "+15550198/TYPE=PLMN", 0x00, // To (second recipient: group MMS)
            0x82, "bob@example.com", 0x00, //  Cc: email
            0x96, "Pics", 0x00, //             Subject
            0x8A, 0x80, //                     Message-Class personal
            0x8F, 0x81, //                     X-Mms-Priority normal (not modelled)
            0x99, 0x80, //                     X-Mms-Retrieve-Status: Ok
            0x84, 0x1B, 0xB3, //               Content-Type: Value-length 27, multipart.related (0x33)
            0x89, "application/smil", 0x00, // Type parameter (0x09, constrained-encoding text)
            0x8A, "<smil>", 0x00, //           Start parameter (0x0A)
            0x03, //                           multipart: nEntries = 3
            entry(smilHeaders, smil.toByteArray()),
            entry(textHeaders, text.toByteArray()),
            entry(imageHeaders, jpeg),
        )

        val conf = MmsPdu.parse(pdu) as RetrieveConf
        assertEquals("tx1", conf.transactionId)
        assertEquals(MmsVersion.V1_2, conf.mmsVersion)
        assertEquals("msg-1@mmsc", conf.messageId)
        assertEquals(1_600_000_000L, conf.dateSeconds)
        assertEquals("+15550100", conf.from)
        assertEquals(listOf("+15550199", "+15550198"), conf.to)
        assertEquals(listOf("bob@example.com"), conf.cc)
        assertEquals("Pics", conf.subject)
        assertEquals("application/vnd.wap.multipart.related", conf.contentType)
        assertEquals(RetrieveStatus.OK, conf.retrieveStatus)
        assertEquals(3, conf.parts.size)

        val (p0, p1, p2) = conf.parts
        assertEquals(MmsPart("application/smil", smil.toByteArray(), 106, contentId = "smil", contentLocation = "smil.xml"), p0)
        assertNull(p0.text())
        assertEquals(MmsPart("text/plain", text.toByteArray(), 106, contentId = "text000", contentLocation = "text000.txt"), p1)
        assertEquals(text, p1.text())
        assertEquals("image/jpeg", p2.contentType)
        assertArrayEquals(jpeg, p2.data)
        assertEquals("photo.jpg", p2.fileName)
        assertEquals("image000.jpg", p2.contentLocation)
        assertNull(p2.contentId)
        assertNull(p2.text())
    }

    @Test fun retrieveConfAlternativeEncodings() {
        // Part content types in less common but valid forms.
        val p1 = bytes(
            0x14, "text/plain", 0x00, //         general form, text media; len = 11 + 8 + 1 = 20
            "charset", 0x00, 0x84, //            untyped parameter, Integer-value 4 (ISO-8859-1)
            0x8E, "a.txt", 0x00,
        )
        val p2 = bytes(
            0x11, 0x9E, 0x97, "pic one.jpg", 0x00, 0x99, "x", 0x00, // len 17: image/jpeg + Name(0x17, 1.4) + Start(0x19)
            0xC5, 0x0A, 0x82, 0x98, "pic.jpg", 0x00, //  Content-Disposition (1.4 code 0x45): inline; Filename (0x18)
        )
        val p3Body = bytes("application/x-thing", 0x00, "name", 0x00, "\"q.bin", 0x00)
        val p3Fixed = bytes(0x1F, uv(p3Body.size), p3Body)
        val p4 = bytes("Text/HTML", 0x00) // constrained text form, mixed case
        val p5 = bytes(0x02, 0x01, 0x3E) // general form, Long-integer media 0x3E (vnd.wap.mms-message)
        val pdu = bytes(
            0x8C, 0x84, 0x8D, 0x91, //         retrieve-conf, version 1.1, no transaction id
            0x84, 0xA3, //                     Content-Type: multipart.mixed (0x23) constrained
            0x05,
            entry(p1, bytes("caf", 0xE9)),
            entry(p2, bytes(1, 2, 3)),
            entry(p3Fixed, bytes(9)),
            entry(p4, bytes("<b>x</b>")),
            entry(p5, bytes()),
        )
        val conf = MmsPdu.parse(pdu) as RetrieveConf
        assertNull(conf.transactionId)
        assertEquals(MmsVersion.V1_1, conf.mmsVersion)
        assertEquals("application/vnd.wap.multipart.mixed", conf.contentType)
        assertNull(conf.retrieveStatus)
        val parts = conf.parts
        assertEquals(5, parts.size)
        assertEquals(4, parts[0].charset)
        assertEquals("café", parts[0].text())
        assertEquals("image/jpeg", parts[1].contentType)
        assertEquals("pic one.jpg", parts[1].name)
        assertEquals("pic.jpg", parts[1].fileName)
        assertEquals("application/x-thing", parts[2].contentType)
        assertEquals("q.bin", parts[2].name)
        assertEquals("text/html", parts[3].contentType)
        assertEquals("<b>x</b>", parts[3].text())
        assertEquals("application/vnd.wap.mms-message", parts[4].contentType)
        assertEquals(0, parts[4].data.size)
    }

    @Test fun retrieveConfWithSinglePartBody() {
        val pdu = bytes(0x8C, 0x84, 0x8D, 0x92, 0x84, 0x03, 0x83, 0x81, 0x84, "caf", 0xE9)
        val conf = MmsPdu.parse(pdu) as RetrieveConf
        assertEquals("text/plain", conf.contentType)
        assertEquals(1, conf.parts.size)
        assertEquals("café", conf.parts[0].text())
    }

    @Test fun sendConfOk() {
        val pdu = bytes(
            0x8C, 0x81, //                 m-send-conf
            0x98, "tx-9", 0x00, //         Transaction-Id
            0x8D, 0x92, //                 version 1.2
            0x92, 0x80, //                 X-Mms-Response-Status: Ok
            0x93, "Accepted", 0x00, //     X-Mms-Response-Text (plain Text-string form)
            0x8B, "0123456789", 0x00, //   Message-ID
        )
        assertEquals(SendConf("tx-9", ResponseStatus.OK, "Accepted", "0123456789"), MmsPdu.parse(pdu))
        assertTrue(ResponseStatus.isOk((MmsPdu.parse(pdu) as SendConf).responseStatus))
    }

    @Test fun sendConfError() {
        val pdu = bytes(
            0x8C, 0x81, 0x98, "t", 0x00, 0x8D, 0x90,
            0x92, 0xE3, //                                 Error-permanent-sending-address-unresolved
            0x93, 0x09, 0xEA, "Bad n", 0xC2, 0xBA, 0x00, // Response-Text: UTF-8 "Bad nº"
        )
        val conf = MmsPdu.parse(pdu) as SendConf
        assertEquals(ResponseStatus.ERROR_PERMANENT_SENDING_ADDRESS_UNRESOLVED, conf.responseStatus)
        assertEquals("Bad nº", conf.responseText)
        assertNull(conf.messageId)
        assertFalse(ResponseStatus.isOk(conf.responseStatus))
        assertTrue(ResponseStatus.isPermanent(conf.responseStatus))
        assertTrue(ResponseStatus.isTransient(ResponseStatus.ERROR_TRANSIENT_FAILURE))
    }

    @Test fun deliveryInd() {
        val pdu = bytes(
            0x8C, 0x86, //                         m-delivery-ind
            0x8D, 0x92, //                         version
            0x8B, "msg-77", 0x00, //               Message-ID
            0x97, "+15550111/TYPE=PLMN", 0x00, //  To
            0x85, 0x04, 0x5F, 0x5E, 0x10, 0x01, // Date 1600000001
            0x95, 0x81, //                         X-Mms-Status: Retrieved
        )
        assertEquals(
            DeliveryInd("msg-77", listOf("+15550111"), 1_600_000_001L, MmsStatus.RETRIEVED),
            MmsPdu.parse(pdu),
        )
    }

    @Test fun readOrigInd() {
        val pdu = bytes(
            0x8C, 0x88, 0x8D, 0x92,
            0x8B, "m1", 0x00, //                  Message-ID
            0x97, "alice@example.com", 0x00, //   To
            0x89, 0x15, 0x80, plmnFrom, 0x00, //  From
            0x85, 0x01, 0x10, //                  Date 16 (1-octet Long-integer)
            0x9B, 0x81, //                        X-Mms-Read-Status: deleted without being read
        )
        assertEquals(
            ReadOrigInd("m1", "+15550100", listOf("alice@example.com"), 16L, ReadStatus.DELETED_WITHOUT_READ),
            MmsPdu.parse(pdu),
        )
    }

    @Test fun bodylessPdusNeedNoContentType() {
        assertEquals(
            NotifyRespInd("t", MmsStatus.DEFERRED, reportAllowed = false, mmsVersion = MmsVersion.V1_0),
            MmsPdu.parse(bytes(0x8C, 0x83, 0x98, "t", 0x00, 0x8D, 0x90, 0x95, 0x83, 0x91, 0x81)),
        )
        assertEquals(
            AcknowledgeInd("t", reportAllowed = true, mmsVersion = MmsVersion.V1_2),
            MmsPdu.parse(bytes(0x8C, 0x85, 0x98, "t", 0x00, 0x8D, 0x92)),
        )
    }

    @Test fun unsupportedOrMissingType() {
        // m-mbox-store-req (0x8B) is not supported.
        assertThrows(MmsParseException::class.java) { MmsPdu.parse(bytes(0x8C, 0x8B, 0x8D, 0x92)) }
        assertThrows(MmsParseException::class.java) { MmsPdu.parse(bytes(0x98, "t", 0x00)) }
        assertThrows(MmsParseException::class.java) { MmsPdu.parse(bytes()) }
    }
}
