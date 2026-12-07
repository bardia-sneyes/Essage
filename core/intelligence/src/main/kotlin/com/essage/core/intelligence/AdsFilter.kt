package com.essage.core.intelligence

import com.essage.core.otp.OtpDetector

/** How much advertising the user wants kept out of sight (Settings > Spam filters). */
enum class AdsFilter {
    /** Ads are left alone (they still go to Promotions). */
    Off,

    /** Ads from senders who never sent anything else (codes, bills, payments) are hidden; a service you use may still advertise. */
    Balanced,

    /** Every ad, discount, gift, prize draw and offer is hidden, from anyone. */
    All,
}

/**
 * What the caller knows about the sender's past in this thread; null when it doesn't know.
 *
 * @param replied the user has written in the thread: it is a conversation, never hidden as an ad.
 * @param service the sender has sent codes, payments, bills or other texts people need: a service
 *  the user uses, whose ads [AdsFilter.Balanced] keeps.
 */
data class SenderHistory(val replied: Boolean = false, val service: Boolean = false)

/**
 * The ad decision: whether [AdsFilter] hides a text, from [PurposeModel] plus what the owner taught
 * the phone ([PersonalLayer]). Pure.
 *
 * Never hidden, whatever the model or the owner's teaching says: the user's own texts, a saved
 * contact's, a thread the user has written in, one-time codes, and texts that read like the user's
 * own money or bill ([looksPersonalAccount]). A text the model has mostly not seen before is left
 * alone too: it may be in a language or style the model was not trained on.
 */
object AdsJudge {

    /** How sure the model must be that a text is an ad, per setting. */
    const val THRESHOLD_ALL = 0.67f
    const val THRESHOLD_BALANCED = 0.8f

    /** The model (or the owner's teaching) must know at least this share of the text's features... */
    const val MIN_COVERAGE = 0.45f

    /** ...and at least this many of them. */
    const val MIN_KNOWN = 12

    /** A bill or debt of the reader's: enough on its own. */
    private val OWED = TextNormalizer.keywords(
        "بدهی", "صورت حساب", "قبض", "سررسید", "مهلت پرداخت", "قابل پرداخت", "جریمه دیرکرد", "تسویه",
        "amount due", "due date", "your bill", "overdue", "past due",
        suffixes = true,
    )

    /** Words about the reader's account that count only next to an amount. */
    private val ACCOUNT = TextNormalizer.keywords(
        "موجودی", "مانده", "برداشت", "واریز", "شماره پیگیری", "کد رهگیری", "balance", "debited", "credited",
        suffixes = true,
    )
    private val AMOUNT = Regex("[0-9][0-9,٬.]*\\s*(?:ریال|ريال|تومان|تومن|rial|irr|\\$|usd|eur)", RegexOption.IGNORE_CASE)

    /** The reader's national ID number, quoted in full. */
    private val NATIONAL_ID = Regex(
        "(?:کد\\s*ملی|شماره\\s*ملی|national\\s+(?:id|code|number))\\s*(?:شما|your)?\\s*[:：]?\\s*[0-9]{10}(?![0-9])",
        RegexOption.IGNORE_CASE,
    )

    /** A percentage: "up to 70%", "۲۰ درصد". */
    private val PERCENT = Regex("[0-9]\\s?[%٪]|[%٪]\\s?[0-9]|[0-9]\\s?درصد")

    /** Ads that mention a bill: "pay your bill in our app and win…". Seen with [OWED], the text is still an ad. */
    private val PRIZE = TextNormalizer.keywords(
        "قرعه کشی", "برنده", "جایزه", "هدیه", "شانس", "win", "prize", "gift",
        suffixes = true,
    )

    /**
     * The user's own money or bill: a debt, bill or due date (unless it comes with a prize draw:
     * "pay your bill with us and win"), or a balance, debit or credit together with an amount.
     * Narrow on purpose: ads talk about money too, but rarely about what the reader owes or holds.
     */
    fun looksPersonalAccount(body: String): Boolean {
        val text = TextNormalizer.normalize(body)
        // A text that quotes the reader's national ID is about them: an insurance or tax record, a fine.
        if (NATIONAL_ID.containsMatchIn(text)) return true
        val prize = PRIZE.containsMatchIn(text)
        if (OWED.containsMatchIn(text) && !prize) return true
        // "Deposit 2,000,000 and get up to 70%": an amount with an offer is an ad.
        return ACCOUNT.containsMatchIn(text) && AMOUNT.containsMatchIn(text) && !prize && !PERCENT.containsMatchIn(text)
    }

    /** Why [hides] said yes: `ads:model` (the shared model) or `ads:learned` (the owner's teaching tipped it). */
    fun hides(
        input: MessageInput,
        ads: AdsFilter,
        model: PurposeModel?,
        personal: PersonalLayer = PersonalLayer.EMPTY,
    ): String? {
        if (ads == AdsFilter.Off) return null
        if (ads == AdsFilter.Balanced && input.history?.service == true) return null
        return hides(input, threshold(ads), model, personal)
    }

    /** [hides] for any [threshold]; the trainer uses it to print what other thresholds would do. */
    internal fun hides(input: MessageInput, threshold: Float, model: PurposeModel?, personal: PersonalLayer = PersonalLayer.EMPTY): String? {
        if (!input.isIncoming || input.senderIsContact || input.body.isBlank()) return null
        if (input.history?.replied == true) return null
        if (model == null && personal.isEmpty) return null

        // The model first: it is cheap, and most texts stop here. The protections below only
        // run for a text it would hide.
        val found = PurposeFeatures.of(input.body, input.sender)
        val known = found.count { model?.knows(it) == true || personal.knows(it) }
        if (known < MIN_KNOWN || known < MIN_COVERAGE * found.size) return null
        val p = model?.guess(found)?.marketing ?: threshold
        val base = PurposeModel.logit(p) - PurposeModel.logit(threshold)
        val learned = personal.margin(found)
        if (base + learned <= 0f) return null
        val otp = OtpDetector.detect(input.body, input.sender)
        if (otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD) return null
        if (looksPersonalAccount(input.body)) return null
        return if (base > 0f) "ads:model" else "ads:learned"
    }

    private fun threshold(ads: AdsFilter): Float = if (ads == AdsFilter.Balanced) THRESHOLD_BALANCED else THRESHOLD_ALL

    /**
     * How far the shared model's ad probability is past the setting's threshold, in log-odds:
     * above zero hides. With [AdsFilter.Off] it is measured against [THRESHOLD_ALL], which is what
     * the owner's teaching is learned against.
     */
    fun margin(found: IntArray, ads: AdsFilter, model: PurposeModel?): Float {
        val threshold = threshold(ads)
        val p = model?.guess(found)?.marketing ?: threshold
        return PurposeModel.logit(p) - PurposeModel.logit(threshold)
    }
}
