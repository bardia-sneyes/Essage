package com.essage.core.intelligence

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The purpose model, the ad decision and the owner's own layer. All texts here are made up. */
class PurposeModelTest {

    private val model: PurposeModel = checkNotNull(PurposeModel.bundled) { "The shipped model is missing" }

    private fun incoming(body: String, sender: String = "+989990012345", contact: Boolean = false, history: SenderHistory? = null) =
        MessageInput(body = body, sender = sender, senderIsContact = contact, history = history)

    private val ad = "🔥فقط امروز ۷۰٪ تخفیف روی همه کالاها🔥 حراج بزرگ پایان فصل، خرید اقساطی بدون ضامن با کد PAY70 👇 shop.ir/off لغو11"

    @Test
    fun featuresAreStableAndSorted() {
        // The hash is part of the model file format: it must never change.
        assertEquals(-0x7ee3623b, PurposeFeatures.hash(""))
        assertEquals(PurposeFeatures.hash("w:test"), PurposeFeatures.hash(StringBuilder("w:test")))
        val a = PurposeFeatures.of("کد تایید ۱۲۳۴۵", "BANK")
        assertArrayEquals(a, PurposeFeatures.of("کد تایید 99999", "BANK"))
        assertArrayEquals(a, a.sortedArray())
        // Arabic letter forms read like Persian ones.
        assertArrayEquals(PurposeFeatures.of("کیف", null), PurposeFeatures.of("كيف", null))
    }

    @Test
    fun patternsHashedInPlaceMatchTheSpelledOutPatterns() {
        for (body in listOf(ad, "Hi 👋🏽 see you at 8", "کد تایید: ۱۲۳۴ \n www.example.com", "a", "")) {
            val padded = " " + PurposeFeatures.clean(body) + " "
            val points = padded.codePoints().toArray()
            val expected = HashSet<Int>()
            for (n in 2..4) {
                for (i in 0..points.size - n) {
                    val gram = String(points, i, n)
                    if (gram.isNotBlank()) expected += PurposeFeatures.hash("c:$gram")
                }
            }
            val actual = PurposeFeatures.of(body, null).toSet()
            assertTrue("missing patterns for <$body>", actual.containsAll(expected))
        }
    }

    @Test
    fun aModelSurvivesWritingAndReading() {
        val out = ByteArrayOutputStream()
        model.write(out)
        val again = PurposeModel.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(model.size, again.size)
        assertArrayEquals(model.guess(ad, null).probabilities, again.guess(ad, null).probabilities, 1e-6f)
    }

    @Test
    fun theShippedModelReadsCommonTexts() {
        assertEquals(MessagePurpose.Marketing, model.guess(ad, "+989990012345").purpose)
        assertEquals(MessagePurpose.Otp, model.guess("کد تایید شما: 482913 این کد را در اختیار دیگران قرار ندهید", "BANK").purpose)
    }

    @Test
    fun allHidesAnAdAndOffHidesNothing() {
        assertEquals("ads:model", AdsJudge.hides(incoming(ad), AdsFilter.All, model))
        assertNull(AdsJudge.hides(incoming(ad), AdsFilter.Off, model))
    }

    @Test
    fun whatPeopleNeedIsNeverHidden() {
        // A contact, a thread the user wrote in, and a service the user uses under Balanced.
        assertNull(AdsJudge.hides(incoming(ad, contact = true), AdsFilter.All, model))
        assertNull(AdsJudge.hides(incoming(ad, history = SenderHistory(replied = true)), AdsFilter.All, model))
        assertNull(AdsJudge.hides(incoming(ad, history = SenderHistory(service = true)), AdsFilter.Balanced, model))
        assertEquals("ads:model", AdsJudge.hides(incoming(ad, history = SenderHistory(service = true)), AdsFilter.All, model))
        // A code, and a bill, even with an offer attached.
        assertNull(AdsJudge.hides(incoming("کد تایید شما 482913 است. ۵۰٪ تخفیف ویژه با کد OFF50 لغو11"), AdsFilter.All, model))
        val bill = "کاربر عزیز سررسید قسط شما فرا رسیده است. با پرداخت بدهی در جشنواره تا ۹۰٪ تخفیف بگیرید 🔥 لغو11"
        assertTrue(AdsJudge.looksPersonalAccount(bill))
        assertNull(AdsJudge.hides(incoming(bill), AdsFilter.All, model))
        // "Pay your bill with us and win" is an ad, not a bill.
        assertFalse(AdsJudge.looksPersonalAccount("قبض‌هاتو با اپ پرداخت کن و در قرعه‌کشی خودرو شرکت کن"))
        // A record that quotes the reader's national ID is theirs.
        assertTrue(AdsJudge.looksPersonalAccount("بیمه‌شده گرامی به کد ملی ۰۰۱۲۳۴۵۶۷۸، سابقه مهرماه شما ثبت شد"))
        // An amount with an offer is an ad, though it says "deposit"; a deposit with a balance is not.
        assertFalse(AdsJudge.looksPersonalAccount("واریز ۵۰۰,۰۰۰ تومان و دریافت تا ۳۰٪ سود هدیه"))
        assertTrue(AdsJudge.looksPersonalAccount("واریز به حساب: ۵۰۰,۰۰۰ ریال\nمانده: ۲,۱۰۰,۰۰۰ ریال"))
        // The user's own texts.
        assertNull(AdsJudge.hides(incoming(ad).copy(isIncoming = false), AdsFilter.All, model))
    }

    @Test
    fun textTheModelHasNotSeenIsLeftAlone() {
        val german = "Hallo Anna, wir treffen uns morgen um acht Uhr am Bahnhof. Bring bitte den Schlüssel mit."
        assertNull(AdsJudge.hides(incoming(german, "+491700000000"), AdsFilter.All, model))
    }

    @Test
    fun theOwnersTeachingMovesTheDecisionAndForgettingUndoesIt() {
        val text = "سمینار رایگان توسعه کسب و کار با حضور اساتید برجسته، ثبت نام محدود، همین امروز تماس بگیرید"
        val input = incoming(text)
        val base = AdsJudge.margin(PurposeFeatures.of(text, input.sender), AdsFilter.All, model)
        fun taught(hide: Boolean) = PersonalLayer.train(List(5) { Feedback(PurposeFeatures.of(text, input.sender), hide) }) {
            AdsJudge.margin(it, AdsFilter.All, model)
        }
        val keep = taught(hide = false)
        val hide = taught(hide = true)
        assertTrue(keep.margin(PurposeFeatures.of(text, input.sender)) < 0f)
        assertTrue(hide.margin(PurposeFeatures.of(text, input.sender)) > 0f)
        assertNull(AdsJudge.hides(input, AdsFilter.All, model, keep))
        assertNotNull(AdsJudge.hides(input, AdsFilter.All, model, hide))
        // An empty layer changes nothing.
        assertEquals(if (base > 0f) "ads:model" else null, AdsJudge.hides(input, AdsFilter.All, model, PersonalLayer.EMPTY))
        // Teaching can't reach past the protections: a code stays.
        val code = "کد تایید شما 551023 است"
        val pushy = PersonalLayer.train(List(20) { Feedback(PurposeFeatures.of(code, input.sender), true) }) { 0f }
        assertNull(AdsJudge.hides(incoming(code), AdsFilter.All, model, pushy))
    }

    @Test
    fun trainingIsDeterministicAndKeepsOnlySharedFeatures() {
        val seed = File("training/seed.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split('\t', limit = 4) }
            .map { (purpose, sender, _, text) ->
                TrainingExample(PurposeFeatures.of(text.replace("\\n", "\n"), sender), MessagePurpose.valueOf(purpose.replaceFirstChar { it.uppercase() }), sender)
            }
        val a = PurposeTraining.train(seed, minSenders = 3, epochs = 10)
        val b = PurposeTraining.train(seed, minSenders = 3, epochs = 10)
        assertArrayEquals(a.guess(ad, null).probabilities, b.guess(ad, null).probabilities, 0f)
        // A word only one sender used is not kept.
        val lonely = TrainingExample(PurposeFeatures.of("zyxwvut", "ONLY"), MessagePurpose.Personal, "ONLY")
        assertFalse(PurposeTraining.train(seed + lonely, minSenders = 3, epochs = 1).knows(PurposeFeatures.wordFeature("zyxwvut")))
    }
}
