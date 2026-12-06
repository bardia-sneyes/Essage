package com.essage.app.backup

import com.essage.app.inbox.InboxItem
import com.essage.core.data.BackupMessageInfo
import com.essage.core.data.OtpRuleSet
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.RuleCategorizer
import com.essage.core.intelligence.SenderPattern
import com.essage.core.intelligence.SpamFilter
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisAnnotatorTest {
    private val rules = RuleCategorizer()

    private fun annotator(
        spam: SpamFilter = SpamFilter.EMPTY,
        blocked: Set<String> = emptySet(),
        contacts: Map<String, String> = emptyMap(),
        threads: List<AnalysisThread> = emptyList(),
        settled: Boolean = true,
    ) = AnalysisAnnotator(
        spam = spam,
        otpRules = OtpRuleSet.EMPTY,
        rules = rules,
        blocked = blocked,
        contactName = { contacts[it] },
        inbox = { threads to settled },
    )

    private fun incoming(body: String, address: String = "BANK", threadId: Long = 4) =
        BackupMessageInfo(threadId, address, body, dateMillis = 1_000, isIncoming = true, isMms = false)

    private fun annotate(a: AnalysisAnnotator, message: BackupMessageInfo) = runBlocking { a.message(message) }

    @Test
    fun `an outgoing message only carries thread and contact fields`() {
        val a = annotator(contacts = mapOf("+15550100199" to "Sam"))
        val fields = annotate(a, BackupMessageInfo(9, "+15550100199", "see you", 5, isIncoming = false, isMms = false))
        assertEquals(mapOf("threadId" to 9L, "isContact" to true, "contactName" to "Sam"), fields)
    }

    @Test
    fun `a code message reports detection and confidence but never the code`() {
        val fields = annotate(annotator(), incoming("Your verification code is 482913. Do not share it."))
        assertEquals(true, fields["otpDetected"])
        assertTrue((fields["otpConfidence"] as Float) >= 0.6f)
        assertEquals("Otp", fields["category"])
        assertFalse(fields.toString().contains("482913"))
        assertEquals("not_spam", fields["spamVerdict"])
        assertEquals("none", fields["spamReason"])
    }

    @Test
    fun `an ordinary text is not a code`() {
        val fields = annotate(annotator(), incoming("Lunch at 12?", address = "+15550100199"))
        assertEquals(false, fields["otpDetected"])
        assertNull(fields["otpConfidence"])
        assertEquals(false, fields["isContact"])
    }

    @Test
    fun `user spam word, sender pattern and allow list each give their reason`() {
        val filter = SpamFilter(
            words = listOf("free prize"),
            spamSenders = listOf(SenderPattern("+98990", isPrefix = true)),
            allowedSenders = listOf(SenderPattern("GOODCO")),
        )
        val word = annotate(annotator(filter), incoming("Claim your FREE PRIZE now", address = "PROMO"))
        assertEquals("spam", word["spamVerdict"])
        assertEquals("user_spam_word", word["spamReason"])
        assertEquals(listOf("word-list:free prize"), word["spamDetails"])

        val sender = annotate(annotator(filter), incoming("hello", address = "+989901234567"))
        assertEquals("user_spam_sender", sender["spamReason"])
        assertEquals("spam", sender["spamVerdict"])

        val allowed = annotate(annotator(filter), incoming("free prize inside", address = "GOODCO"))
        assertEquals("not_spam", allowed["spamVerdict"])
        assertEquals("allow_list", allowed["spamReason"])
    }

    @Test
    fun `a blocked sender is reported first`() {
        val a = annotator(blocked = setOf("5550100199"))
        val fields = annotate(a, incoming("hi there", address = "+1 555 010 0199"))
        assertEquals(true, fields["blockedSender"])
        assertEquals("blocked_sender", fields["spamReason"])
        assertEquals("spam", fields["spamVerdict"])
    }

    @Test
    fun `the built in classifier is named when the lists have no say`() {
        val text = "URGENT: your account is suspended. Verify now at http://bit.ly/x9Kd2 or lose access, claim your free gift card"
        val fields = annotate(annotator(), incoming(text, address = "+447700900123"))
        assertEquals(MessageCategory.Spam.name, fields["category"])
        assertEquals("spam", fields["spamVerdict"])
        assertEquals("builtin_classifier", fields["spamReason"])
    }

    @Test
    fun `contact names are looked up once per address`() {
        var lookups = 0
        val a = AnalysisAnnotator(SpamFilter.EMPTY, OtpRuleSet.EMPTY, rules, emptySet(), { lookups++; "Sam" }, { emptyList<AnalysisThread>() to true })
        repeat(3) { annotate(a, incoming("hi", address = "+1 (555) 010-0199")) }
        annotate(a, incoming("hi", address = "15550100199"))
        assertEquals(1, lookups)
    }

    @Test
    fun `thread analysis joins the inbox view with what the export saw`() {
        val conversation = Conversation(4, listOf(Recipient("BANK", null, null)), "Your code is 123456", 9_000, 1)
        val item = InboxItem(conversation, code = "123456", category = MessageCategory.Otp, isPinned = true, isMuted = true)
        val a = annotator(
            spam = SpamFilter(spamSenders = listOf(SenderPattern("NOPE"))),
            blocked = setOf("bank"),
            threads = listOf(AnalysisThread(item, archived = false)),
            settled = false,
        )
        annotate(a, incoming("one"))
        annotate(a, incoming("two"))
        annotate(a, BackupMessageInfo(4, "BANK", "stop", 3, isIncoming = false, isMms = false))
        val thread = runBlocking { a.threads() }.single()

        assertEquals(4L, thread["threadId"])
        assertEquals(listOf("BANK"), thread["addresses"])
        assertEquals("Otp", thread["inboxCategory"])
        assertEquals(false, thread["inboxSettled"])
        assertEquals(true, thread["userSent"])
        assertEquals(2, thread["incomingCount"])
        assertEquals(1, thread["outgoingCount"])
        assertEquals(true, thread["pinned"])
        assertEquals(false, thread["archived"])
        assertEquals(true, thread["muted"])
        assertEquals(true, thread["blocked"])
        val why = thread["inboxWhy"] as Map<*, *>
        assertEquals(true, why["codeInLatestMessage"])
        assertEquals(false, why["senderOnSpamList"])
        assertEquals(false, why["isContact"])
        assertFalse(thread.toString().contains("123456"))
    }
}
