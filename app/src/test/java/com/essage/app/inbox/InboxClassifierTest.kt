package com.essage.app.inbox

import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxClassifierTest {
    private val fakeDetector: (String, String?) -> OtpMatch? = { body, _ ->
        Regex("\\b\\d{6}\\b").find(body)?.let { OtpMatch(it.value, if ("code" in body) 0.9f else 0.3f, it.range.first, it.range.last + 1) }
    }

    private fun conversation(address: String, snippet: String, name: String? = null) = Conversation(
        threadId = 1L,
        recipients = listOf(Recipient(address, name, null)),
        snippet = snippet,
        dateMillis = 0L,
        unreadCount = 0,
    )

    @Test
    fun confidentCodeIsOtpNotPersonal() {
        val item = InboxClassifier.classify(conversation("+15550100", "Your code is 482913"), fakeDetector, 0.6f)
        assertEquals("482913", item.code)
        assertFalse(item.personal)
    }

    @Test
    fun lowConfidenceIsIgnored() {
        val item = InboxClassifier.classify(conversation("+15550100", "Order 482913 shipped"), fakeDetector, 0.6f)
        assertNull(item.code)
        assertTrue(item.personal)
    }

    @Test
    fun alphanumericSenderIsNotPersonal() {
        assertFalse(InboxClassifier.classify(conversation("BANK", "Hello"), fakeDetector, 0.6f).personal)
        assertFalse(InboxClassifier.classify(conversation("72345", "Hello"), fakeDetector, 0.6f).personal)
    }

    @Test
    fun savedContactIsPersonal() {
        assertTrue(InboxClassifier.classify(conversation("BANK", "Hi", name = "My Bank"), fakeDetector, 0.6f).personal)
    }

    @Test
    fun filters() {
        val items = listOf(
            InboxClassifier.classify(conversation("+15550100", "Your code is 482913"), fakeDetector, 0.6f),
            InboxClassifier.classify(conversation("+15550101", "See you"), fakeDetector, 0.6f),
            InboxClassifier.classify(conversation("SHOP", "Sale"), fakeDetector, 0.6f),
        )
        assertEquals(3, InboxClassifier.filter(items, InboxFilter.All).size)
        assertEquals(1, InboxClassifier.filter(items, InboxFilter.Personal).size)
        assertEquals(1, InboxClassifier.filter(items, InboxFilter.Codes).size)
    }

    @Test
    fun likelyPerson() {
        assertTrue(InboxClassifier.isLikelyPerson("+1 (555) 010-0100"))
        assertFalse(InboxClassifier.isLikelyPerson("12345"))
        assertFalse(InboxClassifier.isLikelyPerson("AMAZON"))
    }
}
