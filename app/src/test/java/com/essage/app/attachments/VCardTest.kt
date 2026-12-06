package com.essage.app.attachments

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VCardTest {

    @Test
    fun buildsVersion3WithNameAndNumbers() {
        val text = VCard.build(ContactCard("Mara Okafor", listOf("+1 555 123 0001", "+15551230002")))
        assertEquals(
            "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Mara Okafor\r\nN:Okafor;Mara;;;\r\n" +
                "TEL;TYPE=CELL,PREF:+1 555 123 0001\r\nTEL;TYPE=CELL:+15551230002\r\nEND:VCARD\r\n",
            text,
        )
    }

    @Test
    fun escapesSpecialCharacters() {
        val text = VCard.build(ContactCard("Okafor, Mara; Jr", listOf("+1")))
        assertTrue(text.contains("FN:Okafor\\, Mara\\; Jr\r\n"))
    }

    @Test
    fun dropsBlankAndDuplicateNumbers() {
        val text = VCard.build(ContactCard("Dad", listOf("+1", " ", "+1")))
        assertEquals(1, Regex("TEL").findAll(text).count())
        assertTrue(text.contains("N:Dad;;;;"))
    }

    @Test
    fun roundTrips() {
        val card = ContactCard("Okafor, Mara; Jr", listOf("+15551230001", "+15551230002"))
        assertEquals(card, VCard.parse(VCard.build(card)))
    }

    @Test
    fun roundTripsPersian() {
        val card = ContactCard("سارا احمدی", listOf("+989121234567"))
        assertEquals(card, VCard.parse(VCard.build(card)))
    }

    @Test
    fun readsVersion21QuotedPrintable() {
        val text = listOf(
            "BEGIN:VCARD",
            "VERSION:2.1",
            "N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:;=D8=B3=D8=A7=D8=B1=D8=A7;;;",
            "FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D8=B3=D8=A7=D8=B1=D8=A7=20=D8=A7=",
            "=D8=AD=D9=85=D8=AF=DB=8C",
            "TEL;CELL:+989121234567",
            "END:VCARD",
        ).joinToString("\r\n")
        assertEquals(ContactCard("سارا احمدی", listOf("+989121234567")), VCard.parse(text))
    }

    @Test
    fun readsFoldedLinesAndAppleGroups() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Jonathan Appleseed-\r\n Smith\r\n" +
            "item1.TEL;type=pref:(555) 010-9999\r\nTEL;VALUE=uri:tel:+15550100\r\nEND:VCARD\r\n"
        assertEquals(
            ContactCard("Jonathan Appleseed-Smith", listOf("(555) 010-9999", "+15550100")),
            VCard.parse(text),
        )
    }

    @Test
    fun fallsBackToStructuredNameThenOrganisationThenNumber() {
        assertEquals("Dr. Mara J Okafor", VCard.parse("BEGIN:VCARD\nN:Okafor;Mara;J;Dr.;\nEND:VCARD")?.name)
        assertEquals("Acme Inc", VCard.parse("BEGIN:VCARD\nORG:Acme Inc;Sales\nTEL:+1\nEND:VCARD")?.name)
        assertEquals("+1", VCard.parse("BEGIN:VCARD\nTEL:+1\nEND:VCARD")?.name)
    }

    @Test
    fun rejectsNonCards() {
        assertNull(VCard.parse("hello"))
        assertNull(VCard.parse("BEGIN:VCARD\nVERSION:3.0\nEND:VCARD"))
    }

    @Test
    fun fileNameIsSafe() {
        assertEquals("Mara Okafor.vcf", VCard.fileName(ContactCard("Mara Okafor", emptyList())))
        assertEquals("a b.vcf", VCard.fileName(ContactCard("a/b", emptyList())))
        assertEquals("contact.vcf", VCard.fileName(ContactCard("  ", emptyList())))
    }

    @Test
    fun numbersWrittenDifferentlyAreOneNumber() {
        val phones = listOf("+1 (555) 123-0001", "+15551230001", "٠٩١٢ ١٢٣", "0912 123", "*123#")
        assertEquals(listOf("+1 (555) 123-0001", "٠٩١٢ ١٢٣", "*123#"), VCard.distinctNumbers(phones))
        val text = VCard.build(ContactCard("Mara", phones))
        assertEquals(3, Regex("TEL").findAll(text).count())
        assertEquals(listOf("+1 (555) 123-0001", "٠٩١٢ ١٢٣", "*123#"), VCard.parse(text)?.phones)
    }

    @Test
    fun plusKeepsInternationalAndLocalNumbersApart() {
        assertEquals(2, VCard.distinctNumbers(listOf("+441234", "01234")).size)
    }

    @Test
    fun honoursCharsetOfNonQuotedPrintableValues() {
        val bytes = "BEGIN:VCARD\r\nVERSION:2.1\r\nFN;CHARSET=ISO-8859-1:Jos\u00e9 M\u00fcller\r\nTEL:+1\r\nEND:VCARD\r\n"
            .toByteArray(Charsets.ISO_8859_1)
        assertEquals("Jos\u00e9 M\u00fcller", VCard.parse(bytes)?.name)
    }

    @Test
    fun bytesWithoutCharsetAreUtf8AndBomIsIgnored() {
        val text = "BEGIN:VCARD\r\nFN:\u0633\u0627\u0631\u0627\r\nTEL:+98\r\nEND:VCARD\r\n"
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)
        assertEquals(ContactCard("\u0633\u0627\u0631\u0627", listOf("+98")), VCard.parse(bytes))
        assertEquals("\u0633\u0627\u0631\u0627", VCard.parse("\uFEFF" + text)?.name)
    }

    @Test
    fun quotedPrintableBytesUseTheirCharset() {
        val bytes = "BEGIN:VCARD\r\nFN;ENCODING=QUOTED-PRINTABLE;CHARSET=ISO-8859-1:Jos=E9\r\nEND:VCARD\r\n".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Jos\u00e9", VCard.parse(bytes)?.name)
    }

    @Test
    fun aBigFoldedPhotoDoesNotHideTheNumberAfterIt() {
        val photo = "A".repeat(300_000).chunked(75).joinToString("\r\n ")
        val text = "BEGIN:VCARD\r\nFN:Mara\r\nPHOTO;ENCODING=b;TYPE=JPEG:$photo\r\nTEL:+15551230001\r\nEND:VCARD\r\n"
        assertEquals(ContactCard("Mara", listOf("+15551230001")), VCard.parse(text.toByteArray()))
    }

    @Test
    fun familyNameGoesFirstInCjkNames() {
        assertEquals("\u5c71\u7530\u592a\u90ce", VCard.parse("BEGIN:VCARD\nN:\u5c71\u7530;\u592a\u90ce;;;\nEND:VCARD")?.name)
        val text = VCard.build(ContactCard("\u5c71\u7530 \u592a\u90ce", listOf("+81")))
        assertTrue(text.contains("N:\u5c71\u7530;\u592a\u90ce;;;"))
        assertTrue(VCard.build(ContactCard("Mara Okafor", listOf("+1"))).contains("N:Okafor;Mara;;;"))
    }

    @Test
    fun truncationNeverSplitsAnEmoji() {
        val name = "a".repeat(59) + "\uD83D\uDE00" + "tail"
        val file = VCard.fileName(ContactCard(name, emptyList()))
        assertEquals("a".repeat(59) + ".vcf", file)
        assertEquals("abc", VCard.takeWithoutSplittingPairs("abc", 60))
    }
}
