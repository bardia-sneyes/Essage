package com.essage.core.intelligence

import com.essage.core.otp.OtpDetector

/**
 * Keyword/feature scoring [Categorizer] for English and Persian/Arabic SMS.
 *
 * Decision order:
 * 1. A confident OTP (via `core:otp`) is [MessageCategory.Otp], even from a contact.
 * 2. A saved contact is [MessageCategory.Personal].
 * 3. A link plus scam bait (prize, urgency, "verify your account", parcel-fee, judicial notice…),
 *    weighted up for shortened/odd/look-alike links and links from unknown phone numbers, is
 *    [MessageCategory.Spam]. So is a court notice with any link but the judiciary's own: real
 *    ones never carry a link.
 * 4. Otherwise each machine category sums the weights of its matched signals; the best one wins
 *    over [MessageCategory.Personal] when strong enough. Automated senders (short codes,
 *    alphanumeric ids) that match nothing become [MessageCategory.Alert].
 *
 * The signal tables are plain data so new languages/keywords can be added without touching the
 * decision logic.
 */
class RuleCategorizer(
    private val extractor: Extractor = RuleExtractor(),
) : Categorizer {

    private class Signal(val name: String, val regex: Regex, val weight: Float)

    private class Scored(var score: Float = 0f, val reasons: MutableList<String> = ArrayList())

    override fun categorize(input: MessageInput): CategoryResult {
        val body = input.body
        if (body.isBlank()) return CategoryResult(MessageCategory.Personal, 0.3f, listOf("empty"))

        val otp = OtpDetector.detect(body, input.sender)
        if (otp != null && otp.confidence >= OtpDetector.POPUP_THRESHOLD) {
            return CategoryResult(MessageCategory.Otp, otp.confidence.coerceAtMost(0.99f), listOf("otp"))
        }
        if (input.senderIsContact) {
            return CategoryResult(MessageCategory.Personal, 0.95f, listOf("contact"))
        }

        val t = TextNormalizer.normalize(body)
        val extractions = extractor.extract(body, input.sender)
        val kind = input.senderKind
        val automated = kind.isAutomated

        // ------------------------------------------------------------ spam
        val spam = if (input.spamRules) spamScore(t, extractions, kind) else null
        if (spam != null) return spam

        // ------------------------------------------------------------ machine categories
        val scores = linkedMapOf(
            MessageCategory.Transaction to score("transaction", t, TRANSACTION),
            MessageCategory.Delivery to score("delivery", t, DELIVERY),
            MessageCategory.Promotion to score("promotion", t, PROMOTION),
            MessageCategory.Alert to score("alert", t, ALERT),
        )
        val types = extractions.mapTo(HashSet()) { it.type }
        fun boost(c: MessageCategory, w: Float, why: String) {
            val s = scores.getValue(c)
            if (s.score > 0f || w >= 1f) { s.score += w; s.reasons.add(why) }
        }
        if (ExtractionType.Amount in types) boost(MessageCategory.Transaction, 0.6f, "transaction:amount")
        if (ExtractionType.AccountNumber in types) boost(MessageCategory.Transaction, 0.5f, "transaction:account")
        if (ExtractionType.TrackingNumber in types) boost(MessageCategory.Delivery, 1.2f, "delivery:tracking-number")
        if (ExtractionType.DateTime in types) boost(MessageCategory.Alert, 0.2f, "alert:date")
        // Imperative marketing beats past-tense money words ("10% cashback on purchases").
        if (PROMO_STRONG.containsMatchIn(t)) boost(MessageCategory.Promotion, 0.5f, "promotion:strong")

        // "A suspicious payment on your account", from somebody's mobile: no bank and no courier writes from one.
        if (input.spamRules && kind == SenderKind.Phone && PHISHING.any { it.containsMatchIn(t) }) {
            scores.getValue(MessageCategory.Transaction).score = 0f
            scores.getValue(MessageCategory.Delivery).score = 0f
        }

        val factor = when (kind) {
            SenderKind.Phone -> 0.8f // people text from phones; services usually do not
            else -> 1f
        }
        for (s in scores.values) s.score *= factor

        val personal = personalScore(t, body, kind, extractions)
        val best = scores.maxByOrNull { it.value.score }!!
        val bestScore = best.value.score

        if (automated) {
            if (bestScore >= 0.6f) return result(best.key, best.value, scores.values + personal)
            val reasons = listOf("sender:automated") + best.value.reasons
            return CategoryResult(MessageCategory.Alert, 0.45f, reasons)
        }
        if (bestScore >= 1.0f && bestScore > personal.score) {
            return result(best.key, best.value, scores.values + personal)
        }
        return result(MessageCategory.Personal, personal, scores.values)
    }

    private fun result(category: MessageCategory, winner: Scored, others: Collection<Scored>): CategoryResult {
        val s = winner.score
        val r = others.filter { it !== winner }.maxOfOrNull { it.score } ?: 0f
        val conf = (0.45f + 0.22f * minOf(s, 2.5f) - 0.15f * minOf(r, s)).coerceIn(0.3f, 0.97f)
        return CategoryResult(category, conf, winner.reasons.toList())
    }

    private fun score(prefix: String, t: String, signals: List<Signal>): Scored {
        val out = Scored()
        for (sig in signals) {
            if (sig.regex.containsMatchIn(t)) {
                out.score += sig.weight
                out.reasons.add("$prefix:${sig.name}")
            }
        }
        return out
    }

    // ---------------------------------------------------------------- personal

    private fun personalScore(t: String, body: String, kind: SenderKind, ex: List<Extraction>): Scored {
        val out = Scored()
        if (kind.isAutomated) return out
        fun add(w: Float, why: String) { out.score += w; out.reasons.add("personal:$why") }
        when (kind) {
            SenderKind.Phone -> add(0.6f, "phone-sender")
            SenderKind.Unknown -> add(0.3f, "unknown-sender")
            else -> {}
        }
        var cues = 0f
        for (sig in PERSONAL) if (sig.regex.containsMatchIn(t)) { cues += sig.weight; out.reasons.add("personal:${sig.name}") }
        if ('?' in t) { cues += 0.3f; out.reasons.add("personal:question") }
        if (body.codePoints().anyMatch { it in 0x1F300..0x1FAFF || it in 0x2600..0x27BF }) {
            cues += 0.4f; out.reasons.add("personal:emoji")
        }
        if (body.length < 80 && ex.none { it.type == ExtractionType.Url }) { cues += 0.3f; out.reasons.add("personal:short") }
        out.score += minOf(cues, 1.6f)
        return out
    }

    // ---------------------------------------------------------------- spam

    private fun spamScore(t: String, ex: List<Extraction>, kind: SenderKind): CategoryResult? {
        val reasons = ArrayList<String>()
        var bait = 0f
        var prize = false
        for (sig in SPAM_BAIT) {
            if (sig.regex.containsMatchIn(t)) {
                bait += sig.weight
                reasons.add("spam:${sig.name}")
                if (sig.name == "prize" || sig.name == "fa-prize") prize = true
            }
        }
        val urls = ex.filter { it.type == ExtractionType.Url }
        if (COURT.containsMatchIn(t) && urls.any { !isOfficial(it.value) }) {
            return CategoryResult(MessageCategory.Spam, 0.9f, listOf("spam:court-link") + reasons)
        }
        if (bait == 0f) return null
        var link = 0f
        for (u in urls) {
            val (w, why) = linkSuspicion(u.value)
            if (w > link) link = w
            if (why != null) reasons.add("spam-link:$why")
        }
        if (urls.isNotEmpty() && kind == SenderKind.Phone) { link += 0.5f; reasons.add("spam-link:phone-sender") }
        if (kind.isAutomated && OPT_OUT.containsMatchIn(t)) { bait -= 0.8f; reasons.add("spam:has-opt-out") }
        val isSpam = if (urls.isNotEmpty()) {
            (bait >= 1.0f && (link >= 0.5f || bait >= 1.7f)) ||
                // A stranger's mobile number, a link that hides where it goes, and something to fear or to gain.
                (kind == SenderKind.Phone && bait >= 0.7f && link >= 1.0f)
        } else {
            prize && bait >= 1.8f
        }
        if (!isSpam) return null
        val conf = (0.5f + 0.15f * (bait + link)).coerceIn(0.5f, 0.97f)
        return CategoryResult(MessageCategory.Spam, conf, reasons)
    }

    private fun host(url: String): String = TextNormalizer.normalize(url).substringAfter("://")
        .substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').trimEnd('.')

    private fun isOfficial(url: String): Boolean = host(url).let { h -> OFFICIAL.any { h == it || h.endsWith(".$it") } }

    private fun linkSuspicion(url: String): Pair<Float, String?> {
        val host = host(url)
        if (IP_HOST.matches(host)) return 1.2f to "ip-host"
        if (host.startsWith("xn--") || host.contains(".xn--")) return 1.0f to "punycode"
        if (host.contains('-') && LOOKALIKE.containsMatchIn(host)) return 1.0f to "look-alike"
        val tld = host.substringAfterLast('.')
        if (tld in ODD_TLDS) return 0.9f to "odd-tld"
        if (SHORTENERS.any { host == it || host.endsWith(".$it") }) return 0.6f to "shortener"
        return 0f to null
    }

    companion object {
        private fun en(name: String, weight: Float, vararg f: String) =
            Signal(name, TextNormalizer.keywords(*f), weight)

        /** Arabic-script keywords may take suffixes (حسابتان, کارتتان). */
        private fun fa(name: String, weight: Float, vararg f: String) =
            Signal(name, TextNormalizer.keywords(*f, suffixes = true), weight)

        /** Both [a] and [b] somewhere in the text, in any order. For normalised text, so "ا" for "آ". */
        private fun both(a: String, b: String) = Regex("(?=[\\s\\S]*(?:$a))(?=[\\s\\S]*(?:$b))^[\\s\\S]")

        private val SHORTENERS = setOf(
            "bit.ly", "bitly.com", "tinyurl.com", "goo.gl", "cutt.ly", "rb.gy", "is.gd", "ow.ly", "shorturl.at",
            "tiny.cc", "s.id", "rebrand.ly", "t.ly", "v.gd", "qr.ae", "b2n.ir", "yun.ir", "l1nk.dev", "shrtco.de",
            "t.co", "lnkd.in", "bl.ink", "short.io", "tinu.be",
        )
        private val ODD_TLDS = setOf(
            "xyz", "top", "click", "live", "online", "site", "buzz", "icu", "tk", "ml", "ga", "cf", "gq", "work",
            "support", "help", "cc", "ws", "gd", "vip", "loan", "win", "rest", "cfd", "sbs", "lol", "quest",
        )
        private val LOOKALIKE = Regex(
            "verify|secure|login|log-in|signin|update|account|support|redeliver|delivery|parcel|track|refund|bank|" +
                "pay|toll|wallet|claim|prize|gift|reward|usps|fedex|dhl|apple|paypal|amazon|netflix|irs|post|" +
                "shaparak|adliran|sana|edalat|yaraneh|sahamedalat|mellat|melli|saman",
        )
        /** Where a text about a court case may send people. */
        private val OFFICIAL = listOf("gov.ir", "adliran.ir", "eadl.ir")

        private val COURT = TextNormalizer.keywords(
            "ابلاغیه قضایی", "ابلاغیه الکترونیک", "ابلاغیه جدید", "ابلاغیه شما", "ابلاغیه ای", "احضاریه", "سامانه ثنا", "پرونده قضایی", "شکواییه", "شکایتی علیه شما", "شکایت علیه شما",
            "علیه شما شکایت", suffixes = true,
        )

        private val IP_HOST = Regex("\\d{1,3}(\\.\\d{1,3}){3}")

        private val OPT_OUT = TextNormalizer.keywords(
            "unsubscribe", "reply stop", "text stop", "txt stop", "stop to end", "stop to opt out", "stop to quit",
            "stop to cancel", "stop to unsubscribe", "opt out", "opt-out", "optout", "stop2end", "stop2quit",
            "لغو11", "لغو 11", "لغو ۱۱", "انصراف", "الغاء الاشتراک",
        )

        private val PROMO_STRONG = Regex(
            "\\d+ ?% ?(off|discount|cashback|تخفیف|خصم)|خصم \\d+ ?%|" + OPT_OUT.pattern + "|" +
                TextNormalizer.keywords("shop now", "buy now", "order now", "use code", "promo code", "کد تخفیف").pattern,
        )

        private val TRANSACTION = listOf(
            en("debit", 1.0f, "debited", "withdrawn", "withdrawal", "deducted", "has been charged", "was charged",
                "spent", "purchased", "txn", "transaction", "transactions", "deposited", "refunded", "transferred",
                "credited", "direct deposit", "payment of", "payment received", "payment successful", "paid to",
                "sent you", "you sent", "you received", "received a payment"),
            en("money-words", 0.5f, "payment", "paid", "credit", "debit", "deposit", "transfer", "refund",
                "purchase", "pos", "atm", "bank", "a/c", "acct", "account", "card", "upi", "merchant"),
            en("balance", 0.8f, "avl bal", "available balance", "avail bal", "current balance", "ledger balance",
                "closing balance", "bal", "balance"),
            fa("fa-debit", 1.0f, "برداشت", "واریز", "انتقال", "تراکنش", "مانده", "موجودی", "کسر شد", "بستانکار",
                "بدهکار", "پرداخت شد", "پرداخت موفق", "خرید از", "خرید با کارت", "پایانه", "پذیرنده", "انتقال وجه"),
            fa("fa-money", 0.5f, "حساب", "کارت", "بانک", "پرداخت", "مبلغ", "خرید", "شماره پیگیری", "ریال"),
            fa("ar-debit", 1.0f, "تم خصم", "سحب", "ایداع", "رصید", "تم تحویل مبلغ"),
            fa("ar-money", 0.5f, "بطاقه", "حسابک"),
        )

        private val DELIVERY = listOf(
            en("shipping", 1.0f, "shipped", "out for delivery", "delivered", "dispatched", "courier", "tracking",
                "track your order", "track your package", "track your parcel", "track your shipment", "shipment",
                "in transit", "estimated delivery", "delivery attempt", "attempted delivery", "picked up",
                "is on its way", "is on the way", "arriving today", "arriving tomorrow", "arrives today",
                "arrives tomorrow", "will be delivered", "awaiting collection", "ready for collection",
                "has been collected", "left at"),
            en("package", 0.6f, "package", "parcel", "delivery", "your order", "order", "driver",
                "ups", "usps", "fedex", "dhl", "aramex", "royal mail", "dpd", "hermes", "evri", "canada post"),
            fa("fa-shipping", 1.0f, "مرسوله", "ارسال شد", "تحویل داده شد", "تحویل", "پیک", "کد رهگیری", "تیپاکس",
                "چاپار", "اداره پست", "پست پیشتاز", "پست", "در حال ارسال", "آماده ارسال", "توزیع", "الشحنه",
                "شحنتک", "التوصیل", "مندوب"),
            fa("fa-package", 0.5f, "سفارش", "بسته"),
        )

        private val PROMOTION = listOf(
            en("offer", 1.0f, "sale", "discount", "discounts", "discounted", "coupon", "coupons", "promo", "promo code",
                "voucher", "cashback", "limited time", "shop now", "buy now", "order now", "book now", "free shipping",
                "deal", "deals", "offer", "offers", "exclusive", "black friday", "cyber monday", "clearance",
                "new arrivals", "don't miss", "dont miss", "hurry", "best price", "lowest price", "flash sale",
                "buy one get one", "bogo", "\\d+\\s*%\\s*off", "off everything", "double points", "use code", "save up to",
                "today only", "ends tonight", "ends soon", "shop", "visit us", "subscribe"),
            en("opt-out", 1.0f, "unsubscribe", "reply stop", "text stop", "txt stop", "stop to end", "stop to opt out",
                "stop to quit", "stop to cancel", "stop to unsubscribe", "opt out", "opt-out", "optout", "stop2end",
                "stop2quit", "msg&data rates", "msg & data rates", "msg&data", "msg & data", "data rates may apply"),
            fa("fa-offer", 1.0f, "تخفیف", "جشنواره", "حراج", "فروش ویژه", "پیشنهاد ویژه", "کد تخفیف", "فرصت محدود",
                "فقط تا", "بسته اینترنت", "بسته های اینترنت", "خرید کنید", "سفارش دهید", "ارزان", "قیمت استثنایی",
                "اشتراک ویژه", "عروض", "تخفیض", "آفر"),
            fa("ar-offer", 1.0f, "عرض خاص", "عروض", "تسوق", "تخفیض", "تخفیضات", "خصم حتی"),
            fa("fa-opt-out", 1.2f, "لغو11", "لغو 11", "انصراف", "الغاء الاشتراک"),
            fa("fa-soft", 0.5f, "رایگان", "هدیه", "ثبت نام کنید", "باشگاه مشتریان", "امتیاز", "خصم", "عضو شوید"),
        )

        private val ALERT = listOf(
            en("reminder", 0.8f, "appointment", "reminder", "remind", "reminding", "scheduled", "rescheduled",
                "reservation", "booking", "your account", "your password", "your subscription", "your plan",
                "your bill", "your statement", "your policy", "your prescription", "password changed",
                "password was changed", "password reset", "new sign-in", "new login", "new device", "sign-in attempt",
                "security alert", "alert", "notice", "due on", "due date", "due today", "due tomorrow", "overdue",
                "expire", "expires", "expired", "expiry", "expiration", "renew", "renewal", "renewed", "renews", "outage",
                "maintenance", "flight", "boarding", "gate", "check-in", "vaccine", "vaccination", "prescription",
                "bill", "invoice", "has been updated", "has been changed", "has been activated",
                "has been deactivated", "if this wasn't you", "if this was not you", "cancelled", "canceled",
                "delayed", "reply y to confirm", "reply yes to confirm", "reply c to confirm", "to confirm",
                "weather", "emergency", "storm", "school", "power"),
            fa("fa-reminder", 1.0f, "یادآوری", "نوبت", "قبض", "سررسید", "قطعی برق", "قطعی آب", "قطعی گاز",
                "مهلت پرداخت", "رمز عبور شما تغییر", "دستگاه جدید", "منقضی", "انقضا", "نوبت دهی", "قسط", "اقساط"),
            fa("fa-notice", 0.6f, "اطلاعیه", "هشدار", "مشترک گرامی", "قطعی", "جریمه", "مهلت", "پرواز", "رزرو", "بدهی",
                "ورود به حساب", "تمدید", "پذیرش", "جلسه", "ثبت شد", "لغو شد", "موعد", "تذکیر", "اشعار"),
        )

        private val SPAM_BAIT = listOf(
            en("prize", 1.0f, "congratulations", "congrats", "you won", "you've won", "you have won", "winner",
                "prize", "lottery", "jackpot", "you have been selected", "you've been selected", "gift card",
                "free iphone", "lucky draw", "lucky winner", "reward points expire"),
            en("claim", 0.8f, "claim your", "claim now", "claim it", "to claim", "redeem now", "collect your"),
            fa("fa-prize", 1.0f, "برنده", "قرعه کشی", "جایزه", "ربحت", "جائزه", "مبروک", "فزت"),
            en("urgency", 0.7f, "urgent", "urgently", "immediately", "within 24 hours", "within 24 hrs",
                "within 12 hours", "within 48 hours", "act now", "final notice", "final warning", "last warning",
                "will be suspended", "has been suspended", "is suspended", "will be locked", "has been locked",
                "has been blocked", "will be blocked", "will be disabled", "has been disabled",
                "will be deactivated", "has been deactivated", "will be closed", "will be terminated", "expires today"),
            fa("fa-urgency", 0.7f, "فوری", "مسدود خواهد", "مسدود می شود", "مسدود می گردد", "مسدود شده", "مسدودی",
                "قطع خواهد", "قطع می شود", "قطع می گردد", "غیر فعال شده", "غیر فعال خواهد", "غیر فعال می شود",
                "تا 24 ساعت", "اخطار", "آخرین فرصت"),
            en("credentials", 1.0f, "verify your account", "verify your identity", "verify your details",
                "verify your information", "verify your card", "confirm your account", "confirm your identity",
                "confirm your details", "confirm your information", "confirm your payment", "confirm your card",
                "update your payment", "update your billing", "update your account", "update your card",
                "update your details", "update your information", "unusual activity", "unusual sign-in",
                "suspicious activity", "suspicious login", "reactivate", "restore access", "restore your access",
                "re-enter"),
            fa("fa-credentials", 1.0f, "تایید هویت", "به روز رسانی اطلاعات", "بروزرسانی اطلاعات", "اطلاعات کارت",
                "تحدیث بیانات", "ورود مشکوک", "تراکنش مشکوک", "برداشت مشکوک", "فعالیت مشکوک"),
            // Real services send these too: they only count beside something else.
            fa("fa-recover", 0.4f, "رفع مسدودی", "بازیابی رمز", "فعال سازی مجدد"),
            en("parcel-fee", 1.0f, "on hold", "could not be delivered", "undeliverable", "unpaid customs",
                "customs fee", "unpaid fee", "shipping fee", "redelivery", "redeliver", "incomplete address",
                "invalid address", "wrong address", "update your address", "update address", "unpaid toll",
                "toll balance", "toll violation", "tax refund", "stimulus"),
            Signal("fa-parcel-fee", both("گمرک|ترخیص|(?:ادرس|نشانی)\\s*(?:شما\\s*)?(?:ناقص|نامعتبر|اشتباه)", "هزینه|پرداخت|عوارض|تکمیل|اصلاح"), 1.0f),
            fa("fa-aid", 0.9f, "بسته حمایتی", "بسته معیشتی", "کمک معیشتی", "کمک هزینه معیشتی", "مشمول دریافت",
                "یارانه معیشتی", "یارانه جدید"),
            fa("fa-gov", 1.2f, "ابلاغیه", "سامانه ثنا", "سهام عدالت"),
            fa("fa-gov-soft", 0.6f, "شکایت", "یارانه", "پرونده قضایی", "احضاریه"),
            en("money-scam", 0.8f, "work from home", "investment opportunity", "guaranteed return", "guaranteed profit",
                "guaranteed income", "loan approved", "pre-approved", "bitcoin", "crypto", "usdt", "earn money"),
            fa("fa-money-scam", 0.8f, "بدون ضامن", "وام فوری", "درآمد روزانه", "درآمد میلیونی", "کسب درآمد"),
            en("click", 0.5f, "click here", "click the link", "click below", "click now", "tap here", "tap the link",
                "visit the link", "follow the link", "open the link"),
            fa("fa-click", 0.5f, "کلیک کنید", "روی لینک", "وارد لینک", "لینک زیر", "اضغط", "انقر"),
        )

        /** Bait that only makes sense from a bank or a courier. */
        private val PHISHING = SPAM_BAIT.filter { it.name == "fa-credentials" || it.name == "fa-parcel-fee" }.map { it.regex }

        private val PERSONAL = listOf(
            en("greeting", 0.5f, "hi", "hey", "hello", "yo", "salam"),
            en("chat", 0.5f, "i", "i'm", "im", "i'll", "i've", "me", "my", "we're", "let's", "lets", "lol", "haha",
                "omg", "btw", "pls", "plz", "thx", "gonna", "wanna", "u", "ur", "babe", "bro", "dude", "mom", "dad"),
            fa("fa-greeting", 0.5f, "سلام", "درود"),
            fa("fa-chat", 0.6f, "خوبی", "چطوری", "عزیزم", "مرسی", "داداش", "جان", "فدات", "میای", "کجایی", "باشه",
                "آره", "بیا", "بریم", "میخوام", "میام", "دارم", "هستی", "نمیدونم", "مامان", "بابا", "ممنون"),
        )
    }
}
