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
    fun amountsGetNoChip() {
        assertTrue(actions(e(ExtractionType.Amount, "$12.50", "12.5 USD")).isEmpty())
        assertTrue(actions(e(ExtractionType.Amount, "100,000", "100000 IRR")).isEmpty())
    }

    @Test
    fun longTrackingNumberIsTrackedNotCopied() {
        assertEquals(
            listOf(ChipAction.WebSearch("Track", "track 1Z999AA10123456784")),
            actions(e(ExtractionType.TrackingNumber, "1Z 999 AA1 0123456784", "1Z999AA10123456784")),
        )
        assertEquals(
            listOf(ChipAction.Copy("Copy AB1234", "AB1234"), ChipAction.WebSearch("Track", "track AB1234")),
            actions(e(ExtractionType.TrackingNumber, "AB1234")),
        )
    }

    @Test
    fun onlyShortPlainNumbersAreCopyable() {
        assertTrue(ExtractionActions.copyable("482913"))
        assertTrue(!ExtractionActions.copyable("1234567"))
        assertTrue(!ExtractionActions.copyable("100,000"))
        assertTrue(!ExtractionActions.copyable("12-34"))
        assertTrue(!ExtractionActions.copyable("12'34"))
        assertTrue(!ExtractionActions.copyable("7/23"))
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

        // A date nothing can place gets no chip at all, not a Copy.
        assertTrue(actions(e(ExtractionType.DateTime, "۱۲ مهر", "12 مهر")).isEmpty())
    }

    @Test
    fun allDayEventStartsAtUtcMidnightInAnyZone() {
        val date = java.time.LocalDate.of(2026, 10, 12)
        val utcMidnight = LocalDateTime.of(2026, 10, 12, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        for (id in listOf("Asia/Tehran", "America/Los_Angeles", "UTC")) {
            assertEquals(utcMidnight, ExtractionActions.beginMillis(GuessedTime(date, null), java.time.ZoneId.of(id)))
        }
        // A timed event still follows the zone.
        val tehran = java.time.ZoneId.of("Asia/Tehran")
        assertEquals(
            LocalDateTime.of(2026, 10, 12, 17, 0).atZone(tehran).toInstant().toEpochMilli(),
            ExtractionActions.beginMillis(GuessedTime(date, java.time.LocalTime.of(17, 0)), tehran),
        )
    }

    @Test
    fun timesThatStampTheMessageGetNoCalendarChip() {
        val sent = LocalDateTime.of(2026, 10, 15, 19, 2, 30)
        fun at(text: String, value: String = text) =
            ExtractionActions.actionsFor(e(ExtractionType.DateTime, text, value), "b", null, sent, zone, sentAt = sent)
        assertTrue(at("18:03:45", "18:03").isEmpty())
        assertTrue(at("۱۸:۰۳:۴۵", "18:03").isEmpty())
        assertTrue(at("19:02").isEmpty())
        assertTrue(at("18:55").isEmpty())
        assertTrue(at("2026-10-01").isEmpty())
        assertTrue(at("today at 9am", "today 09:00").isEmpty())
        assertTrue(at("21:00").single() is ChipAction.AddEvent)
        assertTrue(at("tomorrow at 5pm", "tomorrow 17:00").single() is ChipAction.AddEvent)
    }

    @Test
    fun relativeDatesAreReadFromWhenTheMessageWasSent() {
        val sent = LocalDateTime.of(2026, 10, 10, 9, 0)
        fun at(now: LocalDateTime) = ExtractionActions.actionsFor(
            e(ExtractionType.DateTime, "tomorrow at 5pm", "tomorrow 17:00"), "b", null, now, zone, sentAt = sent,
        )
        // Sent yesterday: tomorrow is still ahead, and it is the day after the message.
        val event = at(LocalDateTime.of(2026, 10, 11, 15, 30)).single() as ChipAction.AddEvent
        assertEquals(LocalDateTime.of(2026, 10, 11, 17, 0).toInstant(zone).toEpochMilli(), event.beginMillis)
        // Three weeks later it is long gone.
        assertTrue(at(LocalDateTime.of(2026, 10, 31, 12, 0)).isEmpty())
    }

    @Test
    fun bankTextOffersNothing() {
        val body = "بانک سامان\nواریز مبلغ 50,000,000ریال\nبه 123-456-7890123-1\nمانده 114,318,250\n1405/7/23\n19:02"
        val sent = LocalDateTime.of(2026, 10, 15, 19, 2, 10)
        val chips = ExtractionActions.chipsFor(Intelligence.extract(body, "+989999920000"), body, null, sent, zone, sentAt = sent)
        assertTrue(chips.toString(), chips.isEmpty())

        val withdrawal = "بانک سامان\nبرداشت مبلغ 100,000 خرید کالا\nمانده 64,318,250\n1405/7/23\n18:03:45"
        val stamped = ExtractionActions.chipsFor(Intelligence.extract(withdrawal, null), withdrawal, null, sent, zone, sentAt = sent)
        assertTrue(stamped.toString(), stamped.isEmpty())
    }

    @Test
    fun chipsAreDedupedAndCapped() {
        val many = (1..10).map { e(ExtractionType.Url, "s$it.com", "https://s$it.com") } + e(ExtractionType.Url, "s1.com", "https://s1.com")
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

    @Test
    fun isolateAlwaysWrapsEvenAsciiNumbers() {
        assertEquals("\u2068+989121234567\u2069", isolateAlways("+989121234567"))
        // The conditional one leaves ASCII alone, which is why chips can't use it for numbers.
        assertEquals("+989121234567", isolate("+989121234567"))
    }
}
