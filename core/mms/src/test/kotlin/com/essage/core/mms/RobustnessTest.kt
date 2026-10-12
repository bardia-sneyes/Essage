package com.essage.core.mms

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
}
