package com.essage.app.conversation

import com.essage.core.intelligence.Extraction
import com.essage.core.intelligence.ExtractionType
import com.essage.core.intelligence.Intelligence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class ExtractionActionsTest {
    private val zone = ZoneOffset.UTC
    private val now = LocalDateTime.of(2026, 10, 11, 15, 30)

    private fun e(type: ExtractionType, text: String, value: String = text) = Extraction(type, text, value, 0, text.length)

    private fun actions(x: Extraction, body: String = "body") = ExtractionActions.actionsFor(x, body, "Ana", now, zone)

    @Test
    fun codesAndAccountsGetNoChip() {
        assertTrue(actions(e(ExtractionType.Otp, "482913")).isEmpty())
        assertTrue(actions(e(ExtractionType.AccountNumber, "****1234", "1234")).isEmpty())
    }

    @Test
    fun amountCopiesTheTextAsWritten() {
        assertEquals(
            listOf(ChipAction.Copy("Copy $12.50", "$12.50")),
            actions(e(ExtractionType.Amount, "$12.50", "12.5 USD")),
        )
    }

    @Test
    fun trackingNumberCopiesAndSearches() {
        assertEquals(
            listOf(
                ChipAction.Copy("Copy 1Z999AA10123456784", "1Z999AA10123456784"),
                ChipAction.WebSearch("Track", "track 1Z999AA10123456784"),
            ),
            actions(e(ExtractionType.TrackingNumber, "1Z 999 AA1 0123456784", "1Z999AA10123456784")),
        )
    }

    @Test
    fun urlPhoneAndEmail() {
        assertEquals(
            listOf(ChipAction.OpenUrl("Open example.com", "https://www.example.com/a?b=1")),
            actions(e(ExtractionType.Url, "www.example.com/a?b=1", "https://www.example.com/a?b=1")),
        )
        assertEquals(
            listOf(ChipAction.Dial("Call 0912 345 6789", "09123456789"), ChipAction.Copy("Copy number", "09123456789")),
            actions(e(ExtractionType.PhoneNumber, "0912 345 6789", "09123456789")),
        )
        assertEquals(
            listOf(ChipAction.Compose("Email help@shop.com", "help@shop.com")),
            actions(e(ExtractionType.Email, "Help@Shop.com", "help@shop.com")),
        )
    }

    @Test
    fun dateBecomesCalendarEventOrCopy() {
        val event = actions(e(ExtractionType.DateTime, "tomorrow at 5pm", "tomorrow 17:00"), body = "Dinner tomorrow at 5pm?")
            .single() as ChipAction.AddEvent
        assertEquals(LocalDateTime.of(2026, 10, 12, 17, 0).toInstant(zone).toEpochMilli(), event.beginMillis)
        assertEquals(false, event.allDay)
        assertEquals("Dinner tomorrow at 5pm?", event.title)
        assertEquals("Add tomorrow at 5pm to calendar", event.label)

        assertEquals(
            listOf(ChipAction.Copy("Copy ۱۲ مهر", "۱۲ مهر")),
            actions(e(ExtractionType.DateTime, "۱۲ مهر", "12 مهر")),
        )
    }

    @Test
    fun chipsAreDedupedAndCapped() {
        val many = (1..10).map { e(ExtractionType.Amount, "$$it", "$it USD") } + e(ExtractionType.Amount, "$1", "1 USD")
        val chips = ExtractionActions.chipsFor(many, "b", null, now, zone)
        assertEquals(ExtractionActions.MAX_CHIPS, chips.size)
        assertEquals(chips.distinct(), chips)
    }

    @Test
    fun hostAndTitle() {
        assertEquals("shop.ir", ExtractionActions.hostOf("https://www.shop.ir/x#y"))
        assertEquals("Ana", ExtractionActions.eventTitle("  \n ", "Ana"))
        assertEquals(60, ExtractionActions.eventTitle("x".repeat(100), null).length)
    }

    @Test
    fun endToEndWithTheRuleEngine() {
        val body = "Your parcel 1Z999AA10123456784 arrives tomorrow at 5pm. Track: https://ups.com/t"
        val chips = ExtractionActions.chipsFor(Intelligence.extract(body, "UPS"), body, "UPS", now, zone)
        assertTrue(chips.toString(), chips.any { it is ChipAction.WebSearch })
        assertTrue(chips.toString(), chips.any { it is ChipAction.OpenUrl })
        assertTrue(chips.toString(), chips.any { it is ChipAction.AddEvent })
    }
}
