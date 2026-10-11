package com.essage.app.inbox

import com.essage.core.otp.OtpMatch
import com.essage.core.telephony.Conversation

enum class InboxFilter(val label: String) { All("All"), Personal("Personal"), Codes("OTP") }

data class InboxItem(
    val conversation: Conversation,
    /** The code in the latest message, if it reads like a one-time code. */
    val code: String?,
    val personal: Boolean,
)

/** Rules-first sorting of threads into inbox sections. Pure; the detector is passed in. */
object InboxClassifier {
    private val phoneChars = Regex("^[+0-9 ()\\-.]+$")

    fun classify(conversation: Conversation, detect: (String, String?) -> OtpMatch?, threshold: Float): InboxItem {
        val sender = conversation.recipients.firstOrNull()?.address
        val code = detect(conversation.snippet, sender)?.takeIf { it.confidence >= threshold }?.code
        val personal = code == null && conversation.recipients.any { it.displayName != null || isLikelyPerson(it.address) }
        return InboxItem(conversation, code, personal)
    }

    /** A real phone number (people) rather than a short code or an alphanumeric sender (services). */
    fun isLikelyPerson(address: String): Boolean {
        if (!phoneChars.matches(address)) return false
        return address.count { it.isDigit() } >= 7
    }

    fun filter(items: List<InboxItem>, filter: InboxFilter): List<InboxItem> = when (filter) {
        InboxFilter.All -> items
        InboxFilter.Personal -> items.filter { it.personal }
        InboxFilter.Codes -> items.filter { it.code != null }
    }
}
