package com.essage.core.intelligence

/** Suggests short replies to an incoming message. Swap in a model-backed implementation later. */
interface ReplySuggester {
    /**
     * @param category the message's category when already known; implementations compute it when null.
     * @return up to [max] suggestions, best first; empty when replying makes no sense.
     */
    fun suggest(message: MessageInput, category: MessageCategory? = null, max: Int = 3): List<String>
}

/**
 * Rule-based smart replies for personal messages, in English or Persian (picked from the script of
 * the incoming text). Only [MessageCategory.Personal] messages get suggestions, so codes,
 * marketing and scams never do.
 */
class RuleReplySuggester(
    private val categorizer: Categorizer = RuleCategorizer(),
) : ReplySuggester {

    private class Intent(val name: String, val match: Regex, val replies: List<String>)

    override fun suggest(message: MessageInput, category: MessageCategory?, max: Int): List<String> {
        if (!message.isIncoming || message.body.isBlank() || max <= 0) return emptyList()
        val c = category ?: categorizer.categorize(message).category
        if (c != MessageCategory.Personal) return emptyList()
        val t = TextNormalizer.normalize(message.body).trim()
        val persian = TextNormalizer.isMostlyArabicScript(message.body)
        val intents = if (persian) FA else EN
        val hit = intents.firstOrNull { it.match.containsMatchIn(t) } ?: return emptyList()
        return hit.replies.take(max)
    }

    /** Which intent matched, for tests/diagnostics; null when none. */
    fun intentOf(body: String): String? {
        val t = TextNormalizer.normalize(body).trim()
        val intents = if (TextNormalizer.isMostlyArabicScript(body)) FA else EN
        return intents.firstOrNull { it.match.containsMatchIn(t) }?.name
    }

    companion object {
        private fun kw(vararg f: String) = TextNormalizer.keywords(*f)
        private fun fa(vararg f: String) = TextNormalizer.keywords(*f, suffixes = true)

        private val DAY_OR_TIME = "(?:today|tonight|tomorrow|tmrw|this (?:morning|afternoon|evening|weekend)|" +
            "monday|tuesday|wednesday|thursday|friday|saturday|sunday|next week|at \\d{1,2}(?::\\d{2})?|" +
            "\\d{1,2}(?::\\d{2})? ?(?:am|pm)|noon)"

        /** Ordered: the first matching intent wins. */
        private val EN = listOf(
            Intent(
                "where",
                kw("where are you", "where r u", "where ru", "where u at", "wya", "you here", "are you close",
                    "how far are you", "eta"),
                listOf("On my way", "Almost there", "Be there soon"),
            ),
            Intent(
                "call",
                kw("call me", "give me a call", "can you call", "could you call", "call back", "call me back",
                    "ring me", "call when you can", "call asap"),
                listOf("Calling you soon", "I'll call you later", "Can't talk right now"),
            ),
            Intent(
                "proposal",
                Regex(
                    "(?:" + kw("let's", "lets", "how about", "what about", "shall we", "can we", "could we", "wanna",
                        "want to", "meet", "see you", "dinner", "lunch", "coffee", "drinks", "come over",
                        "pick you up").pattern + ").{0,40}$DAY_OR_TIME|" +
                        "$DAY_OR_TIME.{0,30}(?:" + kw("ok", "okay", "good", "work", "works", "fine").pattern + ")\\s*\\?",
                ),
                listOf("Sounds good", "See you then", "Can we do another time?"),
            ),
            Intent(
                "how-are-you",
                kw("how are you", "how r u", "how are u", "how're you", "how you doing", "how's it going",
                    "hows it going", "how have you been", "what's up", "whats up", "sup"),
                listOf("Good, you?", "Doing well, thanks!", "All good here"),
            ),
            Intent(
                "congrats",
                kw("happy birthday", "hbd", "congratulations", "congrats", "well done", "happy new year",
                    "merry christmas", "happy anniversary", "nowruz mubarak", "happy nowruz"),
                listOf("Thank you!", "Thanks so much!", "Means a lot"),
            ),
            Intent(
                "thanks",
                kw("thanks", "thank you", "thx", "ty", "tysm", "appreciate it", "much appreciated", "thanks a lot"),
                listOf("You're welcome", "Anytime", "No problem"),
            ),
            Intent(
                "sorry",
                kw("sorry", "my bad", "apologies", "i apologize"),
                listOf("No worries", "It's okay", "Don't worry about it"),
            ),
            Intent(
                "question",
                Regex("\\?\\s*\\W*$|^(?:" + kw("are", "is", "do", "does", "did", "can", "could", "will", "would",
                    "should", "have", "has", "were", "was", "shall", "may", "r u", "u coming", "you coming").pattern + ")"),
                listOf("Yes", "No", "Not sure"),
            ),
            Intent(
                "greeting",
                Regex("^(?:" + kw("hi", "hey", "hello", "yo", "hiya", "good morning", "good evening", "salam").pattern +
                    ")[\\s!.,\\p{So}\\p{Sk}]*$"),
                listOf("Hi!", "Hey, what's up?", "Hello!"),
            ),
        )

        private val FA = listOf(
            Intent(
                "where",
                fa("کجایی", "کجا هستی", "کجا موندی", "کی میرسی", "کی می رسی", "رسیدی", "وینی"),
                listOf("تو راهم", "نزدیکم", "الان می‌رسم"),
            ),
            Intent(
                "call",
                fa("زنگ بزن", "بهم زنگ", "به من زنگ", "تماس بگیر", "زنگ بزنی", "زنگ میزنی", "اتصل بی"),
                listOf("الان زنگ می‌زنم", "بعداً زنگ می‌زنم", "الان نمی‌تونم صحبت کنم"),
            ),
            Intent(
                "proposal",
                Regex(
                    "(?:" + fa("فردا", "امشب", "امروز", "پس فردا", "اخر هفته", "شنبه", "یکشنبه", "دوشنبه",
                        "سه شنبه", "چهارشنبه", "پنجشنبه", "جمعه", "ساعت").pattern + ").{0,40}(?:" +
                        fa("بریم", "بیا", "میای", "همدیگه", "ببینیم", "ببینمت", "قرار", "شام", "ناهار", "نهار",
                            "قهوه", "کافه", "خوبه", "اوکیه", "میتونی", "می تونی").pattern + ")|" +
                        "(?:" + fa("بریم", "قرار بذاریم", "همدیگه رو ببینیم", "ببینمت").pattern + ")",
                ),
                listOf("باشه، عالیه", "می‌بینمت", "یه وقت دیگه چطوره؟"),
            ),
            Intent(
                "how-are-you",
                fa("خوبی", "چطوری", "حالت چطوره", "حالت خوبه", "چه خبر", "چخبر", "خوب هستی", "کیف حالک"),
                listOf("خوبم، تو چطوری؟", "مرسی، خوبم", "همه چی خوبه"),
            ),
            Intent(
                "congrats",
                fa("تولدت مبارک", "تبریک", "مبارک باشه", "مبارکه", "عیدت مبارک", "نوروز مبارک", "سال نو مبارک"),
                listOf("ممنونم!", "مرسی عزیزم", "لطف داری"),
            ),
            Intent(
                "thanks",
                fa("مرسی", "ممنون", "متشکر", "سپاس", "دستت درد نکنه", "مچکرم", "شکرا", "مرسیی"),
                listOf("خواهش می‌کنم", "قابلی نداشت", "کاری نکردم"),
            ),
            Intent(
                "sorry",
                fa("ببخشید", "متاسفم", "متأسفم", "شرمنده", "عذر میخوام", "عذرخواهی"),
                listOf("اشکالی نداره", "خواهش می‌کنم", "فدای سرت"),
            ),
            Intent(
                "question",
                Regex("\\?\\s*\\W*$|^(?:" + fa("ایا").pattern + ")|(?:" +
                    TextNormalizer.keywords("میای", "میتونی", "می تونی", "هستی", "داری", "دیدی", "اومدی").pattern + ")\\s*$"),
                listOf("بله", "نه", "مطمئن نیستم"),
            ),
            Intent(
                "greeting",
                Regex("^(?:" + fa("سلام", "درود", "صبح بخیر", "عصر بخیر", "شب بخیر").pattern + ")[\\s!.,\\p{So}\\p{Sk}]*$"),
                listOf("سلام!", "سلام، چطوری؟", "سلام، خوبی؟"),
            ),
        )
    }
}
