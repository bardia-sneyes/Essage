package com.essage.core.data

import com.essage.core.otp.OtpDetector
import com.essage.core.otp.SenderOtpRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpRuleSetTest {
    private val set = OtpRuleSet(
        mapOf(
            ParticipantKey.normalize("+1 555-010-0199") to SenderOtpRule.Pick(0, 5),
            ParticipantKey.normalize("Shop-Alerts") to SenderOtpRule.Never,
        ),
    )

    @Test
    fun matchesSendersTheWayConversationsDo() {
        assertEquals(SenderOtpRule.Pick(0, 5), set.ruleFor("15550100199"))
        assertEquals(SenderOtpRule.Pick(0, 5), set.ruleFor("(555) 010-0199"))
        assertEquals(SenderOtpRule.Never, set.ruleFor("shop-alerts"))
    }

    @Test
    fun unknownOrMissingSendersHaveNoRule() {
        assertNull(set.ruleFor("BANK"))
        assertNull(set.ruleFor(null))
        assertNull(set.ruleFor(""))
        assertNull(OtpRuleSet.EMPTY.ruleFor("BANK"))
    }

    @Test
    fun ruleFromTheSetChangesWhatTheDetectorReturns() {
        val body = "Order 20481 shipped. Your code is 482913."
        assertEquals("482913", OtpDetector.detect(body, "+15550100199")?.code)
        assertEquals("20481", OtpDetector.detect(body, "+15550100199", set.ruleFor("+15550100199"))?.code)
        assertNull(OtpDetector.detect(body, "Shop-Alerts", set.ruleFor("Shop-Alerts")))
    }
}
