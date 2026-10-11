package com.essage.core.intelligence

/**
 * The curated starting list of spam words and phrases, seeded on first run and brought back by
 * "Restore defaults".
 *
 * A single match sends a message to Spam (contacts and one-time codes excepted), so these are
 * the high-precision end of [RuleCategorizer]'s scam bait: whole phrases that real banks,
 * couriers and people rarely write, not lone words like "urgent" or "prize" that the weighted
 * rules handle in context.
 */
object SpamDefaults {

    val ENGLISH: List<String> = listOf(
        // Prize and lottery bait
        "you have won", "you've won", "you won a", "congratulations you won", "lucky winner", "lucky draw",
        "claim your prize", "claim your reward", "claim your gift", "free iphone", "gift card winner",
        "you have been selected", "you've been selected", "lottery winner", "jackpot winner",
        // Credential phishing
        "verify your account", "verify your identity", "confirm your identity", "confirm your account",
        "update your payment", "update your billing", "unusual sign-in activity", "suspicious login attempt",
        "your account has been suspended", "your account will be suspended", "your account has been locked",
        "restore your access", "reactivate your account",
        // Parcel, toll and tax scams
        "unpaid customs fee", "redelivery fee", "package is on hold", "parcel is on hold",
        "update your address", "unpaid toll", "toll violation", "tax refund",
        "stimulus payment",
        // Money scams
        "work from home", "investment opportunity", "guaranteed return", "guaranteed profit", "guaranteed income",
        "loan approved", "pre-approved loan", "earn money fast", "double your money", "crypto investment",
        "bitcoin investment",
    )

    val PERSIAN: List<String> = listOf(
        // Prize and lottery bait
        "برنده شدید", "شما برنده", "برنده خوش شانس", "جایزه نقدی", "جایزه شما", "کارت هدیه رایگان",
        // Judicial and government phishing
        "ابلاغیه الکترونیک", "مشاهده ابلاغیه", "شکایتی علیه شما", "احضاریه", "پرونده قضایی",
        "سهام عدالت شما", "ثبت نام یارانه",
        // Credential phishing
        "بروزرسانی اطلاعات", "به روز رسانی اطلاعات", "اطلاعات کارت خود",
        "حساب شما مسدود خواهد شد",
        // Money scams
        "وام فوری", "وام بدون ضامن", "درآمد میلیونی", "درآمد روزانه", "کسب درآمد از خانه", "سرمایه گذاری با سود تضمینی",
        "سود تضمینی",
    )

    val WORDS: List<String> = ENGLISH + PERSIAN

    /** True when [word] is one of the defaults (compared after normalisation). */
    fun isDefault(word: String): Boolean = SpamFilter.normalizeWord(word) in KEYS

    private val KEYS: Set<String> by lazy { WORDS.mapTo(HashSet()) { SpamFilter.normalizeWord(it) } }
}
