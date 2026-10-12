package com.essage.core.intelligence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRepliesTest {

    private val suggester = RuleReplySuggester()
    private val phone = "+14155550123"

    private fun replies(body: String, sender: String? = phone, contact: Boolean = true) =
        suggester.suggest(MessageInput(body, sender, senderIsContact = contact))

    @Test
    fun englishIntents() {
        assertEquals(listOf("Yes", "No", "Not sure"), replies("Are you coming to the party?"))
        assertEquals(listOf("Yes", "No", "Not sure"), replies("did you finish the report"))
        assertEquals("You're welcome", replies("Thanks so much for the ride!").first())
        assertEquals("On my way", replies("Where are you??").first())
        assertEquals("Calling you soon", replies("Call me when you get this").first())
        assertEquals("Sounds good", replies("Let's meet tomorrow at 6").first())
        assertEquals("Sounds good", replies("How about dinner friday 7:30pm?").first())
        assertEquals("Good, you?", replies("Hey, how are you?").first())
        assertEquals("Thank you!", replies("Happy birthday!! 🎂").first())
        assertEquals("No worries", replies("sorry I'm late").first())
        assertEquals("Hi!", replies("hey!").first())
    }

    @Test
    fun persianIntents() {
        assertEquals(listOf("بله", "نه", "مطمئن نیستم"), replies("فردا شرکت هستی؟"))
        assertEquals("خواهش می‌کنم", replies("خیلی ممنون بابت کمکت").first())
        assertEquals("خواهش می‌کنم", replies("مرسی عزیزم").first())
        assertEquals("تو راهم", replies("کجایی؟").first())
        assertEquals("الان زنگ می‌زنم", replies("هر وقت تونستی بهم زنگ بزن").first())
        assertEquals("باشه، عالیه", replies("فردا ساعت ۵ بریم کافه؟").first())
        assertEquals("خوبم، تو چطوری؟", replies("سلام خوبی؟").first())
        assertEquals("ممنونم!", replies("تولدت مبارک 🎉").first())
        assertEquals("اشکالی نداره", replies("ببخشید دیر شد").first())
        assertEquals("سلام!", replies("سلام").first())
    }

    @Test
    fun arabicDigitsAndQuestionMarkWork() {
        // Persian question mark ؟ is normalised to '?'
        assertEquals("بله", replies("این فیلم رو دیدی؟").first())
    }

    @Test
    fun noRepliesForMachineCategories() {
        assertTrue(replies("Your verification code is 482913", "Google", contact = false).isEmpty())
        assertTrue(replies("Flash sale! 40% off. Shop now? Reply STOP to opt out", "72345", contact = false).isEmpty())
        assertTrue(
            replies("Congratulations! You've won a gift card. Claim now? bit.ly/3abc", "+447700900123", contact = false)
                .isEmpty(),
        )
        assertTrue(replies("Where is my order? It shipped yesterday", "AMAZON", contact = false).isEmpty())
    }

    @Test
    fun explicitCategoryIsRespected() {
        val m = MessageInput("Are you there?", phone)
        assertTrue(suggester.suggest(m, MessageCategory.Spam).isEmpty())
        assertTrue(suggester.suggest(m, MessageCategory.Otp).isEmpty())
        assertTrue(suggester.suggest(m, MessageCategory.Promotion).isEmpty())
        assertEquals("Yes", suggester.suggest(m, MessageCategory.Personal).first())
    }

    @Test
    fun noRepliesForOutgoingOrStatements() {
        assertTrue(suggester.suggest(MessageInput("Are you there?", phone, isIncoming = false)).isEmpty())
        assertTrue(replies("I left the keys on the table").isEmpty())
    }

    @Test
    fun maxIsHonoured() {
        assertEquals(1, suggester.suggest(MessageInput("Are you there?", phone, true), max = 1).size)
    }
}
