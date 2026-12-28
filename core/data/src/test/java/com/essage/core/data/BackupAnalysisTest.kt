package com.essage.core.data

import android.util.JsonReader
import android.util.JsonWriter
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader
import java.io.StringWriter

/** An "export for analysis" file is a normal backup with extra keys, and restores exactly like one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BackupAnalysisTest {

    private class Collected : BackupVisitor {
        var header: BackupHeader? = null
        var prefs: BackupPrefs? = null
        val sms = ArrayList<SmsRecord>()
        val mms = ArrayList<MmsRecord>()

        override fun header(header: BackupHeader) {
            this.header = header
        }

        override fun prefs(prefs: BackupPrefs) {
            this.prefs = prefs
        }

        override fun sms(record: SmsRecord) {
            sms += record
        }

        override fun mms(record: MmsRecord) {
            mms += record
        }
    }

    private val header = BackupHeader(createdAtMillis = 5, includesAttachments = false, smsCount = 2, mmsCount = 1)
    private val sms = listOf(
        SmsRecord("BANK", "Your code is 123456", 1_000, type = 1, read = false),
        SmsRecord("+15550100199", "see you \"soon\"", 2_000, type = 2),
    )
    private val mms = MmsRecord(
        dateSeconds = 3,
        box = 1,
        messageType = 132,
        threadAddresses = listOf("+15550100199"),
        addresses = listOf(MmsAddressRecord("+15550100199", 137, 106)),
        parts = listOf(MmsPartRecord("text/plain", text = "hi", charset = 106)),
    )
    private val analysis = mapOf(
        "threadId" to 7L,
        "isContact" to false,
        "contactName" to null,
        "category" to "Otp",
        "otpConfidence" to 0.93f,
        "badNumber" to Double.NaN,
        "spamReasons" to listOf("word-list:win", "x"),
        "nested" to mapOf("a" to 1, "b" to listOf(true, null)),
    )

    private fun write(annotated: Boolean): String {
        val out = StringWriter()
        val writer = BackupWriter(JsonWriter(out))
        writer.begin(header)
        writer.prefs(BackupPrefs(blocked = listOf("SPAM")))
        sms.forEach { writer.sms(it, if (annotated) analysis else null) }
        writer.startMms()
        writer.mms(mms, if (annotated) analysis else null)
        if (annotated) writer.threads(listOf(analysis, mapOf("threadId" to 8L)))
        writer.end()
        return out.toString()
    }

    private fun read(json: String) = Collected().also { BackupReader(JsonReader(StringReader(json))).read(it) }

    @Test
    fun `annotated export reads back as the same records`() {
        val plain = read(write(annotated = false))
        val annotated = read(write(annotated = true))
        assertEquals(plain.header, annotated.header)
        assertEquals(plain.prefs, annotated.prefs)
        assertEquals(plain.sms, annotated.sms)
        assertEquals(plain.mms, annotated.mms)
        assertEquals(sms, annotated.sms)
        assertEquals(listOf(mms), annotated.mms)
    }

    @Test
    fun `annotations are written inside the records and as a threads array`() {
        val json = write(annotated = true)
        assertEquals(3, Regex("\"analysis\":\\{").findAll(json).count())
        assertTrue(json.contains("\"threads\":[{"))
        assertTrue(json.contains("\"category\":\"Otp\""))
        // Nulls inside a map are left out, a NaN becomes null, nested values stay.
        assertFalse(json.contains("contactName"))
        assertTrue(json.contains("\"badNumber\":null"))
        assertTrue(json.contains("\"nested\":{\"a\":1,\"b\":[true,null]}"))
        // threads come after the mms array and the file stays one object.
        assertTrue(json.indexOf("\"threads\"") > json.indexOf("\"mms\":["))
        assertTrue(json.endsWith("}]}"))
    }

    @Test
    fun `no annotations means no analysis keys and the old shape`() {
        val json = write(annotated = false)
        assertFalse(json.contains("analysis"))
        assertFalse(json.contains("threads"))
    }

    @Test
    fun `threads array with no mms section still closes the file`() {
        val out = StringWriter()
        BackupWriter(JsonWriter(out)).apply {
            begin(header)
            prefs(BackupPrefs())
            sms(sms.first(), analysis)
            threads(listOf(mapOf("threadId" to 1)))
            end()
        }
        val back = read(out.toString())
        assertEquals(1, back.sms.size)
        assertTrue(back.mms.isEmpty())
    }

    @Test
    fun `drafts scheduled messages and code rules round trip`() {
        val prefs = BackupPrefs(
            drafts = listOf(DraftRecord(listOf("+1555", "b"), "half a thought", 9)),
            scheduled = listOf(ScheduledRecord(listOf("+1555"), "later", 99_000, 50)),
            otpRules = listOf(OtpRuleRecord("bank", never = true), OtpRuleRecord("shop", never = false, index = 2, length = 6)),
            money = MoneyData(
                marks = mapOf("Blu||-|5||9" to MoneyMark("Blu||-|5||9", "c-1", "Barg", "1214", "gift", 7), "k" to MoneyMark("k", "fun", note = "x", name = "Ali", business = false, parts = listOf(MoneyPart("fun", 6), MoneyPart("home", 4)))),
                business = mapOf("Blu|" to true, "Saman|1" to false),
                custom = listOf(MoneyCategory("c-1", MoneyCategory.Side.Out, name = "Gym"), MoneyCategory("c-2", MoneyCategory.Side.In, name = "Rent")),
                accountNames = mapOf("Blu|" to "Savings"),
                leftOut = setOf("Blu|"),
                looks = mapOf("fun" to MoneyLook("fun", "Games", "star", true, 3, 90), "home" to MoneyLook("home")),
                rules = listOf(MoneyRule(MoneyRule.Kind.Contact, "shopco", "fun", title = "Shop"), MoneyRule(MoneyRule.Kind.Payee, "shop:barg", contact = "shopco")),
            ),
        )
        val out = StringWriter()
        BackupWriter(JsonWriter(out)).apply {
            begin(header)
            prefs(prefs)
            end()
        }
        assertEquals(prefs, read(out.toString()).prefs)
    }

    @Test
    fun `backup without the new sections reads as empty ones`() {
        val back = read("""{"format":"essage-backup","version":1,"prefs":{"blocked":[]},"sms":[]}""")
        assertTrue(back.prefs!!.drafts.isEmpty())
        assertTrue(back.prefs!!.scheduled.isEmpty())
        assertTrue(back.prefs!!.otpRules.isEmpty())
        assertEquals(MoneyData(), back.prefs!!.money)
    }
}
