package com.essage.core.mms

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import kotlin.random.Random

/** parse() must only ever throw MmsParseException, whatever it is fed. */
class RobustnessTest {

    private fun parseSafely(input: ByteArray) {
        try {
            MmsPdu.parse(input)
        } catch (e: MmsParseException) {
            // expected for malformed input
        } catch (t: Throwable) {
            fail("parse threw ${t::class.java.name}: ${t.message} for input ${input.hex()}")
        }
    }

    private fun validPdus(): List<ByteArray> {
        val media = Smil.withLocations(
            listOf(
                MmsPart("image/jpeg", ByteArray(300) { it.toByte() }, fileName = "a.jpg"),
                MmsPart("text/plain", "héllo".toByteArray(), charset = 106),
            ),
        )
        return listOf(
            MmsPdu.encode(
                SendReq(
                    "tx", to = listOf("+15550100", "a@b.c"), subject = "Süß", dateSeconds = 1_700_000_000,
                    expirySeconds = 3600, parts = listOf(Smil.build(media)) + media,
                ),
            ),
            MmsPdu.encode(NotifyRespInd("tx", MmsStatus.RETRIEVED)),
            MmsPdu.encode(AcknowledgeInd("tx")),
            MmsPdu.encode(ReadRecInd("m", listOf("+1555"), ReadStatus.READ, 5)),
            bytes(
                0x8C, 0x82, 0x98, "T", 0x00, 0x8D, 0x92, 0x89, 0x05, 0x80, "+15", 0x00,
                0x96, 0x04, 0xEA, "ab", 0x00, 0x8E, 0x02, 0x1F, 0x40, 0x88, 0x05, 0x81, 0x03, 0x09, 0x3A, 0x80,
                0x83, "http://x/y", 0x00,
            ),
        )
    }

    @Test fun randomGarbage() {
        val rnd = Random(1234)
        repeat(20_000) {
            val len = rnd.nextInt(0, 64)
            parseSafely(rnd.nextBytes(len))
        }
    }

    @Test fun garbageWithValidPrefix() {
        val rnd = Random(99)
        for (type in 0x80..0x88) {
            repeat(2_000) {
                parseSafely(bytes(0x8C, type, rnd.nextBytes(rnd.nextInt(0, 80))))
            }
        }
    }

    @Test fun everyTruncation() {
        for (pdu in validPdus()) {
            for (n in 0 until pdu.size) parseSafely(pdu.copyOf(n))
        }
    }

    @Test fun randomMutations() {
        val rnd = Random(7)
        val pdus = validPdus()
        repeat(20_000) {
            val src = pdus[rnd.nextInt(pdus.size)].copyOf()
            repeat(rnd.nextInt(1, 4)) {
                val i = rnd.nextInt(src.size)
                src[i] = when (rnd.nextInt(4)) {
                    0 -> rnd.nextInt(256).toByte()
                    1 -> 0x1F
                    2 -> 0xFF.toByte()
                    else -> (src[i].toInt() xor (1 shl rnd.nextInt(8))).toByte()
                }
            }
            parseSafely(src)
        }
    }

    @Test fun hugeDeclaredLengthsDoNotAllocate() {
        // Multipart entry declaring a ~4 GB data length.
        parseSafely(bytes(0x8C, 0x84, 0x8D, 0x92, 0x84, 0xA3, 0x01, 0x01, 0x8F, 0xFF, 0xFF, 0xFF, 0x7F, 0x83))
        // Multipart declaring 2^32-1 entries with no data.
        parseSafely(bytes(0x8C, 0x84, 0x8D, 0x92, 0x84, 0xA3, 0x8F, 0xFF, 0xFF, 0xFF, 0x7F))
        // Length-quote value-length far beyond the input.
        parseSafely(bytes(0x8C, 0x82, 0x96, 0x1F, 0x8F, 0xFF, 0xFF, 0xFF, 0x7F, 0xEA))
    }

    @Test fun emptyHeaderValues() {
        // Empty text values and zero-length value-lengths must be tolerated or rejected cleanly.
        parseSafely(bytes(0x8C, 0x82, 0x98, 0x00, 0x8D, 0x92, 0x96, 0x00, 0x83, 0x00))
        parseSafely(bytes(0x8C, 0x80, 0x98, "t", 0x00, 0x8D, 0x92, 0x89, 0x00, 0x97, 0x00, 0x96, 0x00, 0x84))
        parseSafely(bytes(0x8C, 0x84, 0x96, 0x00, 0x84, 0x00))
        val conf = MmsPdu.parse(bytes(0x8C, 0x84, 0x96, 0x00)) as RetrieveConf
        assertEquals("", conf.subject)
        assertEquals(emptyList<MmsPart>(), conf.parts)
    }

    @Test fun utf16Subjects() {
        // Subject with charset UTF-16BE (1013), UTF-16 with BOM (1015) and UTF-16LE (1014).
        val be = bytes(0x8C, 0x84, 0x96, 0x08, 0x02, 0x03, 0xF5, 0x00, 0x48, 0x00, 0xE9, 0x00)
        assertEquals("H\u00e9", (MmsPdu.parse(be) as RetrieveConf).subject)
        val bom = bytes(0x8C, 0x84, 0x96, 0x0B, 0x02, 0x03, 0xF7, 0xFE, 0xFF, 0x00, 0x48, 0x00, 0x69, 0x00, 0x00)
        assertEquals("Hi", (MmsPdu.parse(bom) as RetrieveConf).subject)
        val le = bytes(0x8C, 0x84, 0x96, 0x08, 0x02, 0x03, 0xF6, 0x48, 0x00, 0xE9, 0x00, 0x00)
        assertEquals("H\u00e9", (MmsPdu.parse(le) as RetrieveConf).subject)
        // A truncated UTF-16 subject (odd byte count) must not escape as anything but MmsParseException.
        for (n in be.indices) parseSafely(be.copyOf(n))
        parseSafely(bytes(0x8C, 0x84, 0x96, 0x06, 0x02, 0x03, 0xF5, 0x00, 0x48, 0x00))
    }

    @Test fun mutatedMultipartBodiesOnlyThrowParseExceptions() {
        val rnd = Random(2024)
        val base = bytes(
            0x8C, 0x84, 0x8D, 0x92, 0x84, 0xA3, 0x02,
            entry(bytes(0x03, 0x83, 0x81, 0xEA, 0x8E, "t.txt", 0x00), "hello".toByteArray()),
            entry(bytes(0x9E, 0xC0, "<i>", 0x00), ByteArray(40) { it.toByte() }),
        )
        repeat(20_000) {
            val src = base.copyOf()
            repeat(rnd.nextInt(1, 5)) { src[rnd.nextInt(7, src.size)] = rnd.nextInt(256).toByte() }
            parseSafely(if (rnd.nextBoolean()) src else src.copyOf(rnd.nextInt(src.size)))
        }
    }
}
