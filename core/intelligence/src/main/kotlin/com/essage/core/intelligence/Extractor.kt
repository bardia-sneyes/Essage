package com.essage.core.intelligence

import com.essage.core.otp.OtpDetector
import java.math.BigDecimal

/** Kinds of key information pulled out of a message. */
enum class ExtractionType {
    Otp,
    Amount,
    TrackingNumber,
    Url,
    PhoneNumber,
    Email,
    DateTime,

    /** Account or card reference; [Extraction.value] is its last four digits. */
    AccountNumber,
}

/**
 * One piece of key information.
 *
 * @param text the span exactly as it appears in the body (`body.substring(start, end)`).
 * @param value a normalised form, by type:
 *  - Otp: the code (ASCII digits/upper-case letters)
 *  - Amount: `"<number> <ISO-ish code>"` or just `"<number>"` when no currency is written, e.g.
 *    `"1500000 IRR"`, `"12.5 USD"`, `"-500000 IRR"`; `IRT` stands for toman
 *  - TrackingNumber: upper-case, spaces removed
 *  - Url: with a scheme (`https://` is added when missing)
 *  - PhoneNumber: digits, with a leading `+` when the text had one
 *  - Email: lower-case
 *  - DateTime: lower-cased with ASCII digits and times as 24h `HH:mm`, e.g. `"tomorrow 17:00"`
 *  - AccountNumber: last four digits
 */
data class Extraction(
    val type: ExtractionType,
    val text: String,
    val value: String,
    val start: Int,
    val end: Int,
)

/** Finds typed spans in a message body. Results are non-overlapping and sorted by [Extraction.start]. */
interface Extractor {
    fun extract(body: String, sender: String? = null): List<Extraction>
}

/** Regex/heuristic [Extractor]; English plus Persian/Arabic keywords and digits. */
class RuleExtractor : Extractor {

    private class Candidate(val type: ExtractionType, val start: Int, val end: Int, val value: String)

    override fun extract(body: String, sender: String?): List<Extraction> {
        if (body.isBlank()) return emptyList()
        val t = TextNormalizer.normalize(body)
        val out = ArrayList<Candidate>()
        otp(body, sender, out)
        emails(t, out)
        urls(body, t, out)
        tracking(t, out)
        accounts(t, out)
        amounts(body, sender, t, out)
        phones(t, out)
        dates(t, out)

        val accepted = ArrayList<Candidate>()
        val ordered = out.sortedWith(
            compareByDescending<Candidate> { PRIORITY.getValue(it.type) }
                .thenByDescending { it.end - it.start }
                .thenBy { it.start },
        )
        for (c in ordered) {
            if (c.end <= c.start) continue
            if (accepted.none { it.start < c.end && c.start < it.end }) accepted.add(c)
        }
        return accepted.sortedBy { it.start }.map {
            Extraction(it.type, body.substring(it.start, it.end), it.value, it.start, it.end)
        }
    }

    // ------------------------------------------------------------------ OTP

    private fun otp(body: String, sender: String?, out: MutableList<Candidate>) {
        val m = OtpDetector.detect(body, sender) ?: return
        if (m.confidence < OtpDetector.POPUP_THRESHOLD) return
        out.add(Candidate(ExtractionType.Otp, m.start, m.end, m.code.uppercase()))
    }

    // ------------------------------------------------------------------ e-mail / url

    private fun emails(t: String, out: MutableList<Candidate>) {
        for (m in EMAIL.findAll(t)) {
            out.add(Candidate(ExtractionType.Email, m.range.first, m.range.last + 1, m.value))
        }
    }

    private fun urls(body: String, t: String, out: MutableList<Candidate>) {
        for (m in URL.findAll(t)) {
            var end = m.range.last + 1
            while (end > m.range.first && body[end - 1] in URL_TRAILING) end--
            if (end <= m.range.first) continue
            val raw = body.substring(m.range.first, end)
            // "call me.In an hour": a bare domain whose TLD is capitalised mid-word ("In", "It") is a
            // sentence with a missing space; the match ran on lower-cased text so it looked like a domain.
            if (!SCHEME_OR_WWW.containsMatchIn(raw) && mixedCaseTld(raw)) continue
            val value = if (Regex("^(?i)https?://").containsMatchIn(raw)) raw else "https://$raw"
            out.add(Candidate(ExtractionType.Url, m.range.first, end, value))
        }
    }

    // ------------------------------------------------------------------ tracking

    private fun tracking(t: String, out: MutableList<Candidate>) {
        fun add(start: Int, end: Int) {
            val v = t.substring(start, end).filter { it.isLetterOrDigit() }.uppercase()
            out.add(Candidate(ExtractionType.TrackingNumber, start, end, v))
        }
        for (r in listOf(UPS, S10, USPS)) for (m in r.findAll(t)) add(m.range.first, m.range.last + 1)
        if (FEDEX_CONTEXT.containsMatchIn(t)) for (m in FEDEX.findAll(t)) add(m.range.first, m.range.last + 1)
        if (DHL_CONTEXT.containsMatchIn(t)) for (m in DHL.findAll(t)) add(m.range.first, m.range.last + 1)
        for (m in TRACKING_GENERIC.findAll(t)) {
            val g = m.groups[1] ?: continue
            if (g.value.count { it.isDigit() } < 4) continue
            var end = g.range.last + 1
            while (end > g.range.first && t[end - 1] == '-') end--
            add(g.range.first, end)
        }
    }

    // ------------------------------------------------------------------ account / card

    private fun accounts(t: String, out: MutableList<Candidate>) {
        fun add(start: Int, end: Int) {
            val digits = t.substring(start, end).filter { it in '0'..'9' }
            if (digits.length < 4) return
            out.add(Candidate(ExtractionType.AccountNumber, start, end, digits.takeLast(4)))
        }
        for (m in MASKED.findAll(t)) add(m.range.first, m.range.last + 1)
        for (m in ENDING.findAll(t)) {
            val g = m.groups[1]!!
            add(g.range.first, g.range.last + 1)
        }
        for (m in ACCOUNT_KEYWORD.findAll(t)) {
            val g = m.groups[1]!!
            var end = g.range.last + 1
            while (end > g.range.first && !t[end - 1].isDigit()) end--
            add(g.range.first, end)
        }
    }

    // ------------------------------------------------------------------ amounts

    private fun amounts(body: String, sender: String?, t: String, out: MutableList<Candidate>) {
        val iranian = iranianContext(body, sender)
        for (m in AMOUNT_CUR_FIRST.findAll(t)) {
            val g = m.groups["c1"]!!
            val original = body.substring(g.range.first, g.range.last + 1)
            if (ambiguousWord(g.value, original, numberFirst = false)) continue
            val cur = currencyCode(g.value, original, iranian)
            val v = amountValue(m.groups["s1"]?.value, m.groups["n1"]!!.value, m.groups["m1"]?.value, cur) ?: continue
            out.add(Candidate(ExtractionType.Amount, m.range.first, m.range.last + 1, v))
        }
        for (m in AMOUNT_NUM_FIRST.findAll(t)) {
            val g = m.groups["c2"]!!
            val original = body.substring(g.range.first, g.range.last + 1)
            if (ambiguousWord(g.value, original, numberFirst = true)) continue
            val cur = currencyCode(g.value, original, iranian)
            val v = amountValue(m.groups["s2"]?.value, m.groups["n2"]!!.value, m.groups["m2"]?.value, cur) ?: continue
            out.add(Candidate(ExtractionType.Amount, m.range.first, m.range.last + 1, v))
        }
        for (m in AMOUNT_KEYWORD.findAll(t)) {
            val kw = m.groups["k"]!!.value
            val num = m.groups["n3"]!!
            // "خرید 2 عدد", "balance 3 items": bare small numbers after a keyword are not money.
            if (num.value.count { it.isDigit() } < 3) continue
            // Iranian bank SMS print bare amounts in rials.
            val cur = if (kw in PERSIAN_AMOUNT_KEYWORDS) "IRR" else null
            val trailingMinus = m.groups["t3"] != null
            val sign = m.groups["s3"]?.value ?: if (trailingMinus) "-" else null
            val v = amountValue(sign, num.value, m.groups["m3"]?.value, cur) ?: continue
            val start = m.groups["s3"]?.range?.first ?: num.range.first
            val end = (m.groups["m3"]?.range?.last ?: m.groups["t3"]?.range?.last ?: num.range.last) + 1
            out.add(Candidate(ExtractionType.Amount, start, end, v))
        }
    }

    private fun amountValue(sign: String?, number: String, multiplier: String?, currency: String?): String? {
        // "1 250 000" read from its last group gives "000": that is never an amount.
        if (number.startsWith("000")) return null
        var n = parseNumber(number.replace(" ", "")) ?: return null
        if (multiplier != null) n = n.multiply(multiplierOf(multiplier))
        val s = if (sign == "-") "-" else ""
        val plain = n.stripTrailingZeros().toPlainString()
        return if (currency == null) "$s$plain" else "$s$plain $currency"
    }

    // ------------------------------------------------------------------ phone numbers

    private fun phones(t: String, out: MutableList<Candidate>) {
        fun add(start: Int, end: Int, minDigits: Int) {
            val text = t.substring(start, end)
            val digits = text.filter { it in '0'..'9' }
            if (digits.length !in minDigits..15) return
            val v = if (text.startsWith("+")) "+$digits" else digits
            out.add(Candidate(ExtractionType.PhoneNumber, start, end, v))
        }
        for (m in PHONE_INTL.findAll(t)) add(m.range.first, m.range.last + 1, 8)
        for (m in PHONE_TRUNK.findAll(t)) add(m.range.first, m.range.last + 1, 10)
        for (m in PHONE_NANP.findAll(t)) add(m.range.first, m.range.last + 1, 10)
        for (m in PHONE_CONTEXT.findAll(t)) {
            val g = m.groups[1]!!
            add(g.range.first, g.range.last + 1, 5)
        }
    }

    // ------------------------------------------------------------------ dates / times

    private fun dates(t: String, out: MutableList<Candidate>) {
        for (m in DATETIME.findAll(t)) {
            var end = m.range.last + 1
            while (end > m.range.first && t[end - 1].isWhitespace()) end--
            val text = t.substring(m.range.first, end)
            if (BARE_SLASH.matches(text) && !plausibleDayMonth(text)) continue
            out.add(Candidate(ExtractionType.DateTime, m.range.first, end, dateTimeValue(text)))
        }
    }

    private fun plausibleDayMonth(s: String): Boolean {
        val (a, b) = s.split('/').map { it.toInt() }
        return a in 1..31 && b in 1..31 && (a <= 12 || b <= 12)
    }

    companion object {
        private val PRIORITY = mapOf(
            ExtractionType.Otp to 100,
            ExtractionType.Email to 95,
            ExtractionType.Url to 90,
            ExtractionType.TrackingNumber to 80,
            ExtractionType.AccountNumber to 75,
            ExtractionType.Amount to 70,
            ExtractionType.PhoneNumber to 60,
            ExtractionType.DateTime to 50,
        )

        // ---------------------------------------------------------- url / email

        // "https://bank.ir@evil.com" is a link to evil.com, not an address.
        private val EMAIL = Regex("(?<!://[^\\s/]{0,40})(?<![a-z0-9._%+\\-])[a-z0-9._%+\\-]+@[a-z0-9\\-]+(\\.[a-z0-9\\-]+)*\\.[a-z]{2,}(?![a-z])")

        internal const val TLDS = "com|net|org|io|ir|me|ly|co|app|link|gl|to|de|uk|us|info|biz|xyz|top|click|site|" +
            "online|live|shop|store|in|ru|tr|ae|sa|ca|au|eu|gov|edu|fr|it|es|nl|tk|ml|ga|cf|gq|icu|buzz|cc|ws|gd|" +
            "page|dev|ai|tv|fm|news|vip|work|support|help|services|cloud"

        internal val URL = Regex(
            "(?:https?://|www\\.)[^\\s<>\"'«»]+|" +
                "(?<![@\\p{L}\\p{N}.\\-_])(?:[a-z0-9](?:[a-z0-9\\-]*[a-z0-9])?\\.)+(?:$TLDS)(?![\\p{L}\\p{N}\\-])(?:[/?#][^\\s<>\"'«»]*)?",
        )

        private const val URL_TRAILING = ".,;:!?)]}'\"،؛…"

        // ---------------------------------------------------------- tracking

        private val UPS = Regex("(?<![a-z0-9])1z[0-9a-z]{16}(?![a-z0-9])")
        private val S10 = Regex("(?<![a-z0-9])[a-z]{2}\\d{9}[a-z]{2}(?![a-z0-9])")
        private val USPS = Regex("(?<![0-9])(?:9[2345]\\d{2}(?: ?\\d{4}){4} ?\\d{2}|420\\d{5}9[2345]\\d{20})(?![0-9])")
        private val FEDEX_CONTEXT = Regex("fedex|fed ex")
        private val FEDEX = Regex("(?<![0-9])(?:\\d{12}|\\d{15}|\\d{20})(?![0-9])")
        private val DHL_CONTEXT = Regex("(?<![a-z])dhl(?![a-z])")
        private val DHL = Regex("(?<![0-9a-z])(?:\\d{10}|jjd\\d{16,18}|jd\\d{18})(?![0-9])")
        private val TRACKING_GENERIC = Regex(
            TextNormalizer.keywords(
                "tracking", "track", "trk", "awb", "waybill", "consignment", "shipment", "parcel",
                "کد رهگیری", "شماره رهگیری", "کد رهگیری مرسوله", "شماره مرسوله", "بارکد پستی", "کد پستی مرسوله",
                "رقم الشحنة", "رقم التتبع",
            ).pattern +
                "(?:\\s*(?:no\\.?|number|num|#|id|code|مرسوله|شما))?\\s*(?:is|:|#|=|-)?\\s*" +
                "([a-z0-9](?:[a-z0-9]|-(?=[a-z0-9])){5,34})(?![a-z0-9])",
        )

        // ---------------------------------------------------------- accounts

        private val MASKED = Regex("(?<![0-9a-z])\\d{0,12}(?:[*•#…]{2,}|xx+)[ -]?\\d{4}(?![0-9])")
        private val ENDING = Regex(
            TextNormalizer.keywords(
                "ending", "ending in", "ending with", "ends with", "ends in", "last 4 digits", "last four digits",
                "منتهی به", "ختم به", "المنتهیه", "المنتهیه ب", "تنتهی ب",
            ).pattern + "(?:\\s*(?:in|with|:|-))?\\s*(\\d{4})(?![0-9])",
        )
        private val ACCOUNT_KEYWORD = Regex(
            TextNormalizer.keywords(
                "a/c", "acct", "account", "card", "کارت", "حساب", "از حساب", "به حساب", "بطاقه", "حسابک",
                suffixes = false,
            ).pattern +
                "(?:\\s*(?:no\\.?|number|num|#|شماره|ending))?\\s*[:#.]?\\s*" +
                "((?:\\d{0,12}(?:[*•x]{2,}|\\.{3})\\d{4}|\\d{4}[*]{2,}|\\d[\\d-]{2,22}\\d))(?![0-9])",
        )

        // ---------------------------------------------------------- amounts

        private const val NUM = "(?:\\d{1,3}(?:[,.'’]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)"
        private val MULT = "(?:k|m|bn|thousand|million|billion|هزار|میلیون|ملیون|میلیارد|الف)"
        private val SYMBOL = "(?:us\\$|ca\\$|a\\$|r\\$|[$€£¥₹﷼₺₽])"
        private val CODE = "(?:(?<![\\p{L}])(?:usd|eur|gbp|irr|irt|inr|aed|sar|try|rub|cad|aud|chf|jpy|cny|rs\\.?|" +
            "rials?|riyals?|tomans?|ریال|تومان|تومن|dollars?|euros?|pounds?|bucks|درهم|دلار|یورو)(?![\\p{L}]))"
        private val CURRENCY = "(?:$SYMBOL|$CODE)"

        private val AMOUNT_CUR_FIRST = Regex(
            "(?<c1>$CURRENCY)\\s?(?<s1>[-+])?\\s?(?<n1>$NUM)(?![0-9])(?:\\s?(?<m1>${MULT})(?![\\p{L}]))?",
        )
        /** "1 250 000": three-digit groups split by spaces (NBSP is a space once normalised); only before a currency. */
        private const val NUM_SPACED = "\\d{1,3}(?: \\d{3})+(?:[.,]\\d{1,2})?(?![0-9])"
        private val AMOUNT_NUM_FIRST = Regex(
            "(?<![0-9.,])(?<s2>[-+])?(?<n2>$NUM_SPACED|$NUM)(?:\\s?(?<m2>${MULT})(?![\\p{L}]))?\\s?(?<c2>$CURRENCY)",
        )
        private val AMOUNT_KEYWORD = Regex(
            "(?<k>" + TextNormalizer.keywords(
                "مبلغ", "برداشت", "واریز", "مانده", "موجودی", "انتقال", "خرید", "سپرده", "بستانکار", "بدهکار",
                "amount", "amt", "avl bal", "available balance", "balance", "bal", "الرصید المتاح", "الرصید", "رصید",
                suffixes = true,
            ).pattern + ")\\s*[:=]?\\s*(?<s3>[-+])?(?<n3>$NUM)(?![0-9])(?:\\s?(?<m3>$MULT)(?![\\p{L}]))?(?<t3>-)?",
        )

        private val PERSIAN_AMOUNT_KEYWORDS = setOf(
            "مبلغ", "برداشت", "واریز", "مانده", "موجودی", "انتقال", "خرید", "سپرده", "بستانکار", "بدهکار",
        )

        /**
         * Currency codes that are also ordinary English words ("please try 3 more times"). They only count
         * when written upper-case; "bucks" is money only after a number ("5 bucks"), never before one.
         */
        private fun ambiguousWord(lower: String, original: String, numberFirst: Boolean): Boolean = when (lower) {
            "try", "rub" -> original != original.uppercase()
            "bucks" -> !numberFirst
            else -> false
        }

        private val SCHEME_OR_WWW = Regex("^(?i)(?:https?://|www\\.)")

        /** True when the host's TLD has both cases ("In", "It"), unlike "com" or "COM". */
        private fun mixedCaseTld(raw: String): Boolean {
            val host = raw.substringBefore('/').substringBefore('?').substringBefore('#')
            val tld = host.substringAfterLast('.')
            return tld != tld.lowercase() && tld != tld.uppercase()
        }

        /**
         * Arabic spelling ريال (Arabic yeh) is a Gulf riyal; Persian ریال (Farsi yeh) is the Iranian rial.
         * Persian writers often type the Arabic yeh from an Arabic keyboard layout, so it only means
         * SAR when nothing says the message is Iranian ([iranianContext]).
         */
        private fun currencyCode(raw: String, original: String, iranian: Boolean): String {
            val code = currencyCode(raw)
            return if (code == "IRR" && '\u064A' in original && !iranian) "SAR" else code
        }

        /** Letters only Persian has (پ چ ژ گ), or an Iranian +98 sender. */
        private fun iranianContext(body: String, sender: String?): Boolean {
            if (body.any { it == '\u067E' || it == '\u0686' || it == '\u0698' || it == '\u06AF' }) return true
            val s = sender?.let { TextNormalizer.toAsciiDigits(it.trim()) } ?: return false
            return s.startsWith("+98") || s.startsWith("0098")
        }

        private fun currencyCode(raw: String): String = when (val c = raw.trim().trimEnd('.')) {
            "$", "us$", "dollar", "dollars", "bucks", "usd", "دلار" -> "USD"
            "ca$", "cad" -> "CAD"
            "a$", "aud" -> "AUD"
            "r$" -> "BRL"
            "€", "eur", "euro", "euros", "یورو" -> "EUR"
            "£", "gbp", "pound", "pounds" -> "GBP"
            "¥", "jpy" -> "JPY"
            "cny" -> "CNY"
            "₹", "rs", "inr" -> "INR"
            "﷼", "ریال", "rial", "rials", "irr" -> "IRR"
            "تومان", "تومن", "toman", "tomans", "irt" -> "IRT"
            "₺", "try" -> "TRY"
            "₽", "rub" -> "RUB"
            "درهم", "aed" -> "AED"
            "riyal", "riyals", "sar" -> "SAR"
            else -> c.uppercase()
        }

        private fun multiplierOf(m: String): BigDecimal = when (m) {
            "k", "thousand", "هزار", "الف" -> BigDecimal(1_000)
            "m", "million", "میلیون", "ملیون" -> BigDecimal(1_000_000)
            "bn", "billion", "میلیارد" -> BigDecimal(1_000_000_000)
            else -> BigDecimal.ONE
        }

        /** Parses `1,234.56`, `1.234,56`, `12,50`, `1,500,000`, `1'000` into a number. */
        internal fun parseNumber(s: String): BigDecimal? {
            val seps = s.indices.filter { s[it] in ",.'’" }
            if (seps.isEmpty()) return s.toBigDecimalOrNull()
            val last = seps.last()
            val tail = s.length - last - 1
            val lastSep = s[last]
            val isDecimal = tail in 1..2 && (lastSep == '.' || lastSep == ',') &&
                seps.dropLast(1).none { s[it] == lastSep }
            val cleaned = if (isDecimal) {
                s.substring(0, last).filter { it.isDigit() } + "." + s.substring(last + 1)
            } else {
                s.filter { it.isDigit() }
            }
            return cleaned.toBigDecimalOrNull()
        }

        // ---------------------------------------------------------- phones

        private val PHONE_INTL = Regex("(?<![\\p{L}\\p{N}+])\\+\\d[\\d \\-().]{6,18}\\d(?![0-9])")
        private val PHONE_TRUNK = Regex("(?<![0-9+\\-/.,])0\\d{2,3}[ \\-]?\\d{3,4}[ \\-]?\\d{3,4}(?![0-9])")
        private val PHONE_NANP = Regex("(?<![0-9+\\-/.,])(?:\\(\\d{3}\\) ?|\\d{3}[ .\\-])\\d{3}[ .\\-]\\d{4}(?![0-9])")
        private val PHONE_CONTEXT = Regex(
            TextNormalizer.keywords(
                "call", "tel", "phone", "mobile", "contact", "whatsapp", "text", "تماس", "تلفن", "شماره تماس",
                "موبایل", "همراه", "واتساپ", "هاتف", "اتصل",
                suffixes = true,
            ).pattern + "[^0-9\\n]{0,14}?(\\+?\\d[\\d \\-]{3,16}\\d)(?![0-9])",
        )

        // ---------------------------------------------------------- dates

        private const val MONTH = "(?:january|february|march|april|may|june|july|august|september|october|" +
            "november|december|jan|feb|mar|apr|jun|jul|aug|sept|sep|oct|nov|dec)\\.?"
        private const val FA_MONTH = "(?:فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|ابان|آذر|اذر|دی|بهمن|اسفند|" +
            "ژانویه|فوریه|مارس|آوریل|می|ژوئن|ژوئیه|اوت|سپتامبر|اکتبر|نوامبر|دسامبر)"
        private const val WEEKDAY = "(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|" +
            "یک ?شنبه|دو ?شنبه|سه ?شنبه|چهار ?شنبه|پنج ?شنبه|شنبه|جمعه)"
        private const val REL = "(?:today|tonight|tomorrow|tmrw|tmr|yesterday|" +
            "this (?:morning|afternoon|evening|weekend)|next (?:week|month|weekend|" +
            "monday|tuesday|wednesday|thursday|friday|saturday|sunday)|" +
            "پس ?فردا|فردا ?(?:صبح|ظهر|عصر|شب)?|امروز ?(?:صبح|ظهر|عصر)?|امشب|دیروز|" +
            "هفته ?(?:ی)? ?بعد|اليوم|غدا|غدًا)"
        private const val DATE_NUM = "(?:\\d{4}[/\\-.]\\d{1,2}[/\\-.]\\d{1,2}|\\d{1,2}[/\\-.]\\d{1,2}[/\\-.]\\d{2,4}|" +
            "\\d{1,2}/\\d{1,2}(?![/0-9]))"
        private const val DATE_TEXT = "(?:\\d{1,2}(?:st|nd|rd|th)?(?: of)? $MONTH(?:,? \\d{4})?|" +
            "$MONTH \\d{1,2}(?:st|nd|rd|th)?(?![0-9:])(?:,? \\d{4})?|\\d{1,2} $FA_MONTH(?: (?:ماه|\\d{4}))?)"
        private const val AMPM = "(?:am|pm|a\\.m\\.|p\\.m\\.)"
        private const val FA_PART = "(?:صبح|ظهر|عصر|شب|بعد ?از ?ظهر|بعدازظهر)"
        private const val TIME = "(?:\\d{1,2}:\\d{2}(?::\\d{2})?(?: ?$AMPM)?(?![0-9])|\\d{1,2} ?$AMPM|noon|midnight|" +
            "ساعت ?\\d{1,2}(?::\\d{2})?(?: ?$FA_PART)?|\\d{1,2}(?::\\d{2})? ?$FA_PART)"
        private const val CONNECT = "(?:,? (?:at|@|around|by|from|before|after) ?|,? |\\s*-\\s*|،\\s*|\\s+ساعت\\s*)"
        private const val BARE_HOUR = "\\d{1,2}(?![0-9:.,%])"
        private const val DAY = "(?:$REL|(?:$WEEKDAY)(?:,? $DATE_TEXT)?|$DATE_TEXT|$DATE_NUM)"

        private val DATETIME = Regex(
            "(?<![\\p{L}\\p{N}/])(?:$DAY(?:$CONNECT(?:$TIME|(?<=(?:at|@|ساعت) ?)$BARE_HOUR))?|" +
                "(?:(?:at|@) )?$TIME(?:,? (?:on )?$DAY)?)(?![\\p{L}\\p{N}])",
        )
        private val BARE_SLASH = Regex("\\d{1,2}/\\d{1,2}")

        private val TIME_12H = Regex("(\\d{1,2})(?::(\\d{2}))?(?::\\d{2})? ?(am|pm|a\\.m\\.|p\\.m\\.)")
        private val TIME_FA = Regex("(?:ساعت ?)?(\\d{1,2})(?::(\\d{2}))? ?(صبح|ظهر|عصر|شب|بعد ?از ?ظهر|بعدازظهر)")
        private val TIME_AT = Regex("(?:(?<=at |@ |@)|ساعت ?)(\\d{1,2})(?::(\\d{2}))?(?![0-9:])")
        private val TIME_24 = Regex("(?<![0-9])(\\d{1,2}):(\\d{2})(?::\\d{2})?(?![0-9])")

        /** Lower-case, collapse whitespace, rewrite times as `HH:mm` (24h). */
        internal fun dateTimeValue(text: String): String {
            var s = text.replace(Regex("\\s+"), " ").trim()
            fun hhmm(h: Int, m: Int) = "%02d:%02d".format(h, m)
            s = TIME_12H.replace(s) { r ->
                var h = r.groupValues[1].toInt()
                val m = r.groupValues[2].ifEmpty { "0" }.toInt()
                val pm = r.groupValues[3].startsWith("p")
                if (h == 12) h = 0
                if (pm) h += 12
                if (h > 23 || m > 59) r.value else hhmm(h, m)
            }
            s = TIME_FA.replace(s) { r ->
                var h = r.groupValues[1].toInt()
                val m = r.groupValues[2].ifEmpty { "0" }.toInt()
                val part = r.groupValues[3]
                if (part == "شب" && (h == 12 || h == 24)) {
                    h = 0 // 12 شب is midnight
                } else if (part == "شب" && h in 1..5) {
                    // 1-5 شب is the small hours of the night, not 13:00-17:00
                } else if (part != "صبح" && h < 12 && !(part == "ظهر" && h >= 11)) {
                    h += 12
                }
                if (h > 23 || m > 59) r.value else hhmm(h, m)
            }
            s = TIME_AT.replace(s) { r ->
                val h = r.groupValues[1].toInt()
                val m = r.groupValues[2].ifEmpty { "0" }.toInt()
                if (h > 23 || m > 59) r.value else hhmm(h, m)
            }
            s = TIME_24.replace(s) { r -> hhmm(r.groupValues[1].toInt(), r.groupValues[2].toInt()) }
            s = s.replace("noon", "12:00").replace("midnight", "00:00")
            s = s.replace(Regex("(?<![\\p{L}])(?:at|@) ?(?=\\d{2}:\\d{2})"), "").replace(Regex("\\s+"), " ").trim()
            return s
        }
    }
}
