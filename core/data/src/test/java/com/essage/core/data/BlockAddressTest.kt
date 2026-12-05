package com.essage.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockAddressTest {

    @Test
    fun `persian and arabic digits become ascii so the number matches telephony`() {
        assertEquals("09121234567", cleanBlockAddress("۰۹۱۲۱۲۳۴۵۶۷"))
        assertEquals("+989121234567", cleanBlockAddress(" +٩٨٩١٢١٢٣٤٥٦٧ "))
        assertTrue(ParticipantKey.isPhoneNumber(cleanBlockAddress("۰۹۱۲۱۲۳۴۵۶۷")))
        assertEquals(
            ParticipantKey.normalize("+989121234567"),
            ParticipantKey.normalize(cleanBlockAddress("\u200F+۹۸ ۹۱۲ ۱۲۳ ۴۵۶۷\u200E")),
        )
    }

    @Test
    fun `bidi marks are stripped and plain addresses are unchanged`() {
        assertEquals("+15550100199", cleanBlockAddress("\u202A+15550100199\u202C"))
        assertEquals("BANK-ALERT", cleanBlockAddress("BANK-ALERT"))
    }
}
