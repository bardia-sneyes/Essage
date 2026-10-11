package com.essage.app.inbox

import com.essage.core.intelligence.MessageCategory
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Recipient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxHideCodesTest {
    private fun item(category: MessageCategory, pinned: Boolean = false) = InboxItem(
        conversation = Conversation(1L, listOf(Recipient("X", null, null)), "s", 0L, 0),
        code = null,
        category = category,
        isPinned = pinned,
    )

    @Test
    fun codesStayInAllByDefault() {
        assertTrue(InboxClassifier.matches(item(MessageCategory.Otp), InboxFilter.All))
    }

    @Test
    fun hidingCodesLeavesThemOutOfAllButNotCodes() {
        assertFalse(InboxClassifier.matches(item(MessageCategory.Otp), InboxFilter.All, hideCodes = true))
        assertTrue(InboxClassifier.matches(item(MessageCategory.Otp), InboxFilter.Codes, hideCodes = true))
        assertTrue(InboxClassifier.matches(item(MessageCategory.Personal), InboxFilter.All, hideCodes = true))
    }

    @Test
    fun aPinnedCodeThreadStays() {
        assertTrue(InboxClassifier.matches(item(MessageCategory.Otp, pinned = true), InboxFilter.All, hideCodes = true))
    }
}
