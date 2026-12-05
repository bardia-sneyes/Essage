package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NormalizationAndFacadeTest {

    // ---------------------------------------------------------------- digits

    @Test
    fun persianAndArabicIndicDigitsBecomeAscii() {
        assertEquals("0123456789", TextNormalizer.toAsciiDigits("۰۱۲۳۴۵۶۷۸۹"))
        assertEquals("0123456789", TextNormalizer.toAsciiDigits("٠١٢٣٤٥٦٧٨٩"))
        assertEquals("abc 123 xyz", TextNormalizer.toAsciiDigits("abc ١٢٣ xyz"))
        assertEquals("1403/05/12", TextNormalizer.toAsciiDigits("۱۴۰۳/۰۵/۱۲"))
        assertEquals("09", TextNormalizer.toAsciiDigits("０９")) // full-width
    }

    @Test
    fun normalizeKeepsLengthAndUnifiesLetters() {
        val inputs = listOf("مبلغ: ۱۲٬۵۰۰٫۵ ريال", "كد تاييد", "می‌خواهم", "Hello WORLD ٣", "خصم ٥٠٪", "تأیید؟")
        for (s in inputs) assertEquals(s.length, TextNormalizer.normalize(s).length)
        assertEquals("مبلغ: 12,500.5 ریال", TextNormalizer.normalize("مبلغ: ۱۲٬۵۰۰٫۵ ريال"))
        assertEquals("کد تایید", TextNormalizer.normalize("كد تاييد"))
        assertEquals("می خواهم", TextNormalizer.normalize("می‌خواهم"))
        assertEquals("hello world 3", TextNormalizer.normalize("Hello WORLD ٣"))
        assertEquals("what's up", TextNormalizer.normalize("What\u2019s up"))
        assertEquals("it's", TextNormalizer.normalize("it\u02BCs"))
        assertEquals("خصم 50%", TextNormalizer.normalize("خصم ٥٠٪"))
        assertTrue(TextNormalizer.normalize("تأیید؟").endsWith("?"))
    }

    @Test
    fun scriptDetection() {
        assertTrue(TextNormalizer.isMostlyArabicScript("سلام Ali خوبی"))
        assertFalse(TextNormalizer.isMostlyArabicScript("Hello علی how are you"))
        assertFalse(TextNormalizer.isMostlyArabicScript("12345"))
    }

    // ---------------------------------------------------------------- senders

    @Test
    fun senderKinds() {
        assertEquals(SenderKind.Unknown, SenderKind.of(null))
        assertEquals(SenderKind.Unknown, SenderKind.of(" "))
        assertEquals(SenderKind.Alphanumeric, SenderKind.of("VM-HDFCBK"))
        assertEquals(SenderKind.Alphanumeric, SenderKind.of("BankMellat"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("72975"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("+983000123456"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("۳۰۰۰۱۲۳۴"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("98700717"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("+9850001234"))
        assertEquals(SenderKind.Phone, SenderKind.of("+989121234567"))
        assertEquals(SenderKind.Phone, SenderKind.of("09121234567"))
        assertEquals(SenderKind.Phone, SenderKind.of("+1 (415) 555-0123"))
        assertEquals(SenderKind.Email, SenderKind.of("alerts@bank.com"))
        // A bare 98xxxxxx number with an English text is a local number, not a service panel.
        assertEquals(SenderKind.Phone, SenderKind.of("98765432", "Can you call me back?"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("98700717", "رمز پویا: ۴۸۲۹۱۳"))
        assertEquals(SenderKind.ShortCode, SenderKind.of("+9870071", "Can you call me back?"))
        assertEquals(SenderKind.Phone, MessageInput("Can you call me back?", "98765432").senderKind)
        val m = MessageInput("x", "AMAZON")
        assertTrue(m.senderIsAlphanumeric)
        assertFalse(m.senderIsShortCode)
    }

    // ---------------------------------------------------------------- facade

    @Test
    fun facadeAnalyzesAMessage() {
        val personal = Intelligence.analyze(MessageInput("Are we still on for dinner tomorrow at 7pm?", "+14155550123"))
        assertEquals(MessageCategory.Personal, personal.category.category)
        assertEquals(listOf("tomorrow 19:00"), personal.extractions.filter { it.type == ExtractionType.DateTime }.map { it.value })
        assertEquals("Sounds good", personal.replies.first())

        val otp = Intelligence.analyze(MessageInput("کد تایید شما: ۵۵۸۱۲۰", "+9810000123"))
        assertEquals(MessageCategory.Otp, otp.category.category)
        assertEquals("558120", otp.extractions.single { it.type == ExtractionType.Otp }.value)
        assertTrue(otp.replies.isEmpty())
    }

    @Test
    fun enginesArePluggable() {
        val fixed = object : Categorizer {
            override fun categorize(input: MessageInput) = CategoryResult(MessageCategory.Alert, 1f, listOf("model"))
        }
        val engine = MessageIntelligence(categorizer = fixed)
        assertEquals(MessageCategory.Alert, engine.categorize(MessageInput("hi", "+14155550123")).category)
        // the default reply suggester uses the supplied categorizer, so no personal replies now
        assertTrue(engine.suggestReplies(MessageInput("Are you there?", "+14155550123")).isEmpty())
        // thread voting comes for free with the interface
        assertEquals(MessageCategory.Alert, engine.categorizeThread(listOf(MessageInput("a", "X"), MessageInput("b", "X"))).category)

        val previous = Intelligence.engine
        try {
            Intelligence.install(engine)
            assertEquals(MessageCategory.Alert, Intelligence.categorize(MessageInput("hi")).category)
        } finally {
            Intelligence.install(previous)
        }
    }
}
