package com.essage.core.data

import android.util.JsonReader
import android.util.JsonWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader
import java.io.StringWriter

/** android.util.JsonWriter/JsonReader are real only under Robolectric. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupFormatTest {

    private class Collected : BackupVisitor {
        var header: BackupHeader? = null
        var prefs: BackupPrefs? = null
        val sms = ArrayList<SmsRecord>()
        val mms = ArrayList<MmsRecord>()
        val order = ArrayList<String>()

        override fun header(header: BackupHeader) {
            this.header = header
            order += "header"
        }

        override fun prefs(prefs: BackupPrefs) {
            this.prefs = prefs
            order += "prefs"
        }

        override fun sms(record: SmsRecord) {
            sms += record
            order += "sms"
        }

        override fun mms(record: MmsRecord) {
            mms += record
            order += "mms"
        }
    }

    private fun read(json: String) = Collected().also { BackupReader(JsonReader(StringReader(json))).read(it) }

    private val header = BackupHeader(createdAtMillis = 1_700_000_000_000, includesAttachments = true, smsCount = 2, mmsCount = 1)
    private val prefs = BackupPrefs(
        conversations = listOf(
            PrefRecord("5550100199", pinnedAtMillis = 10, archivedAtMillis = null, mutedUntilMillis = MUTED_FOREVER),
            PrefRecord("bank", null, 20, null),
        ),
        blocked = listOf("+15550100100", "SPAM-CO"),
        spam = BackupSpam(
            words = listOf("you have won", "برنده شدید", "Crypto \"Doubler\""),
            senders = listOf(SpamSenderRecord("+98990", isPrefix = true), SpamSenderRecord("PROMO-CO", isPrefix = false)),
            allowed = listOf(SpamSenderRecord("+15551234567", isPrefix = false)),
            learned = listOf(LearnedRecord("Big sale\ttoday \"only\"", "PROMO", hide = true), LearnedRecord("See you at 8", null, hide = false)),
        ),
    )
    private val sms = listOf(
        SmsRecord("+15550100199", "Hello \"world\" é你😀\n2nd line", 1_000, 900, type = 1, read = false, seen = true, status = -1, serviceCenter = "+1555000", protocol = 0),
        SmsRecord("BANK", null, 2_000, 0, type = 2, read = true, seen = true, status = 0, subject = "s", locked = true),
    )
    private val mms = MmsRecord(
        dateSeconds = 3,
        dateSentSeconds = 2,
        box = 1,
        read = true,
        seen = false,
        subject = "Pics",
        subjectCharset = 106,
        messageType = 132,
        messageId = "mid-1",
        contentType = "application/vnd.wap.multipart.related",
        threadAddresses = listOf("+15550100199", "+15550100200"),
        addresses = listOf(MmsAddressRecord("+15550100199", 137, 106), MmsAddressRecord("+15550100200", 151, null)),
        parts = listOf(
            MmsPartRecord("application/smil", text = "<smil/>", contentId = "<smil>"),
            MmsPartRecord("text/plain", text = "caption", charset = 106),
            MmsPartRecord("image/jpeg", name = "a.jpg", fileName = "a.jpg", contentLocation = "a.jpg", data = byteArrayOf(0, 1, 2, -1, 127)),
        ),
    )

    private fun write(): String {
        val out = StringWriter()
        val writer = BackupWriter(JsonWriter(out))
        writer.begin(header)
        writer.prefs(prefs)
        sms.forEach(writer::sms)
        writer.startMms()
        writer.mms(mms)
        writer.end()
        return out.toString()
    }

    @Test
    fun `round trip keeps everything`() {
        val json = write()
        val back = read(json)
        assertEquals(header, back.header)
        assertEquals(prefs, back.prefs)
        assertEquals(sms, back.sms)
        assertEquals(listOf(mms), back.mms)
        assertEquals(listOf("header", "prefs", "sms", "sms", "mms"), back.order)
    }

    @Test
    fun `header comes first in the file so counts are known before messages`() {
        val json = write()
        assertTrue(json.startsWith("{\"format\":\"essage-backup\",\"version\":1,"))
        assertTrue(json.indexOf("\"counts\"") < json.indexOf("\"sms\":["))
    }

    @Test
    fun `backup without mms section is fine`() {
        val out = StringWriter()
        BackupWriter(JsonWriter(out)).apply {
            begin(header.copy(smsCount = 1, mmsCount = 0))
            prefs(BackupPrefs())
            sms(sms.first())
            end()
        }
        val back = read(out.toString())
        assertEquals(1, back.sms.size)
        assertTrue(back.mms.isEmpty())
    }

    @Test
    fun `unknown fields are skipped`() {
        val json = """
            {"format":"essage-backup","version":1,"createdAt":5,"future":{"x":[1,2]},
             "counts":{"sms":1,"mms":0,"calls":3},
             "sms":[{"address":"1","body":"b","date":7,"type":2,"extra":null,"read":true}]}
        """.trimIndent()
        val back = read(json)
        assertEquals(5L, back.header?.createdAtMillis)
        assertEquals(SmsRecord("1", "b", 7, type = 2), back.sms.single())
    }

    @Test
    fun `backups from before the spam lists have no spam section`() {
        val json = """
            {"format":"essage-backup","version":1,"createdAt":5,
             "prefs":{"conversations":[],"blocked":["X"]},"sms":[]}
        """.trimIndent()
        val back = read(json)
        assertEquals(BackupPrefs(blocked = listOf("X"), spam = null), back.prefs)
    }

    @Test
    fun `spam section with missing or unknown fields is read leniently`() {
        val json = """
            {"format":"essage-backup","version":1,
             "prefs":{"spam":{"words":["a"],"senders":[{"pattern":"1400","prefix":true,"note":1},{"prefix":false}],"later":[]}},
             "sms":[]}
        """.trimIndent()
        val back = read(json)
        assertEquals(BackupSpam(words = listOf("a"), senders = listOf(SpamSenderRecord("1400", true))), back.prefs?.spam)
    }

    @Test
    fun `header without messages still reaches the visitor`() {
        val back = read("""{"format":"essage-backup","version":1}""")
        assertEquals(listOf("header"), back.order)
    }

    @Test
    fun `newer version is refused before any message is read`() {
        expectFormatError("""{"format":"essage-backup","version":2,"sms":[{"address":"1","date":1,"type":1}]}""")
    }

    @Test
    fun `foreign or corrupt files are refused`() {
        expectFormatError("""{"format":"something-else","version":1,"sms":[]}""")
        expectFormatError("""[1,2,3]""")
        expectFormatError("""{"format":"essage-backup","version":1,"sms":[{"date":"x"}]}""")
        expectFormatError("""{"format":"essage-backup","version":1,"sms":[""")
    }

    private fun expectFormatError(json: String) {
        try {
            read(json)
            fail("Expected BackupFormatException for $json")
        } catch (e: BackupFormatException) {
            // expected
        }
    }
}
