package com.essage.core.intelligence

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters

/**
 * One discount code read from a text, with what the text says about it. Anything it doesn't say
 * plainly is null: the app shows less rather than something wrong.
 */
data class Discount(
    /** As written, with ASCII digits. */
    val code: String,
    val amountRials: Long? = null,
    val percent: Int? = null,
    /** "Up to" [amountRials] or [percent]. */
    val upTo: Boolean = false,
    /** The most a [percent] takes off. */
    val capRials: Long? = null,
    /** The smallest order it works on. */
    val minRials: Long? = null,
    /** How many times it can be used, when the text says. */
    val uses: Int? = null,
    val freeDelivery: Boolean = false,
    /** The last day it works, or null when the text gives none it can read. */
    val ends: LocalDate? = null,
)

/**
 * Finds discount codes in ads: "کد تخفیف: BAHAR25", "با کد SALE20", "کدPAYX12 اسنپ پی".
 *
 * A code has Latin letters in it, or stands next to an amount and an end date: a bare number after
 * "کد" is more often a login code, an order or a ringback tune. Whether a number is a login code
 * is left to the caller, who can ask [com.essage.core.otp.OtpDetector].
 */
object DiscountCodes {

    /** Cheap look before the real reading: most texts have none of these. */
    fun mayHaveCode(body: String): Boolean = HINTS.any { body.contains(it, ignoreCase = true) }

    /**
     * The codes in [body], in order, without repeats.
     *
     * @param sentAt when it arrived, for "until tomorrow" and "3 days".
     * @param marketing how sure the purpose model is that the text is an ad; asked only when needed.
     */
    fun read(
        body: String,
        sentAt: LocalDateTime,
        marketing: () -> Float = { PurposeModel.bundled?.guess(body, null)?.marketing ?: 0f },
    ): List<Discount> {
        if (!mayHaveCode(body)) return emptyList()
        // Marks gone first, so the raw and the normalised text keep the same indices.
        val raw = TextNormalizer.toAsciiDigits(body.filterNot(::isMark))
        val text = TextNormalizer.normalize(raw)
        val found = find(raw, text, marketing)
        if (found.isEmpty()) return emptyList()
        val ends = ends(text, sentAt)
        val common = if (found.size == 1) offer(text) else null
        return found.map { (code, at) -> (common ?: offer(text, at)).copy(code = code, ends = ends) }
    }

    // ---------------------------------------------------------------- the code

    private fun find(raw: String, text: String, marketing: () -> Float): List<Pair<String, Int>> {
        val offers = OFFER.containsMatchIn(text)
        val plain = NAMED.containsMatchIn(text) || DIRECT.containsMatchIn(raw)
        val ad by lazy(LazyThreadSafetyMode.NONE) { marketing() }
        // "Discount code" says what it is. Anything else has to read like an ad.
        if (!(offers && plain) && ad < (if (offers) AD_WITH_OFFER else AD_WITHOUT_OFFER)) return emptyList()

        // Links, dial codes and addresses hold letters and digits that are no code.
        val blanked = blank(raw, text)
        val codes = LinkedHashMap<String, Pair<String, Int>>()
        val numbers = ArrayList<Pair<String, Int>>()
        fun add(code: String, at: Int) {
            codes.getOrPut(code.uppercase()) { code to at }
        }

        for (keyword in KEYWORD.findAll(text)) {
            val from = keyword.range.last + 1
            val plural = PLURAL.matches(keyword.value)
            var to = minOf(text.length, from + if (plural) REACH_PLURAL else REACH)
            KEYWORD.find(text, from)?.let { to = minOf(to, it.range.first) }
            if (from >= to || OTHER_CODE.matchesAt(text, from)) continue
            for (token in TOKEN.findAll(blanked.substring(from, to))) {
                val word = token.value
                val at = from + token.range.first
                // Cut by the end of the window: not the whole word.
                if (at + word.length == to && to < text.length && text[to].let { it.isLetterOrDigit() && it < '\u0080' }) break
                val gap = blanked.substring(from, at)
                if (!plural && (BLANK in gap || SENTENCE_END.containsMatchIn(gap))) break
                if (word.any { it.isLetter() }) {
                    if (!looksLikeCode(word)) continue
                    // A word of only letters could be a brand, so it must come right after.
                    if (word.none { it.isDigit() } && gap.length > LETTERS_REACH && gap.trimEnd().lastOrNull()?.let { it in SEPARATORS } != true) continue
                    add(word, at)
                    if (!plural) break
                } else if (isNumberCode(word, gap, text.substring(at + word.length))) {
                    numbers.add(word to at)
                    break
                }
            }
        }
        if (codes.isEmpty() && numbers.isNotEmpty() && ad >= AD_WITH_OFFER && END_DATE.containsMatchIn(text) && GAIN.containsMatchIn(text)) {
            numbers.forEach { add(it.first, it.second) }
        }
        if (codes.isEmpty()) {
            // Some ads leave the word "code" out: "PAYX12 با اسنپ پی", "تخفیفSHOP5", "دیجی پی (SHOP)".
            for (token in TOKEN.findAll(blanked)) {
                val word = token.value
                if (word != word.uppercase() || word.none { it.isLetter() } || !looksLikeCode(word)) continue
                val before = text.substring(0, token.range.first)
                val bare = PAY_CODE.matches(word) && PAY_SERVICE.containsMatchIn(text) ||
                    word.any { it.isDigit() } && AFTER_DISCOUNT.containsMatchIn(before.takeLast(16)) ||
                    IN_BRACKETS.containsMatchIn(before.takeLast(16))
                if (bare) add(word, token.range.first)
            }
        }
        return codes.values.toList()
    }

    private fun blank(raw: String, text: String): String {
        val out = raw.toCharArray()
        for (m in NOT_TEXT.findAll(text)) for (i in m.range) out[i] = BLANK
        return String(out)
    }

    private fun looksLikeCode(word: String): Boolean =
        word.length in 2..24 && word.uppercase() !in NOT_CODES && !MEASURE.matches(word.lowercase()) &&
            (word.any { it.isDigit() || it == '-' } || word.count { it.isUpperCase() } >= 2)

    private fun isNumberCode(word: String, gap: String, after: String): Boolean =
        word.length in 5..12 && word.all { it.isDigit() } && word[0] != '0' && NUMBER_GAP.matches(gap) && !COUNTED.matchesAt(after, 0)

    // ---------------------------------------------------------------- what it gives

    private class Money(val rials: Long, val kind: Kind, val upTo: Boolean)

    private enum class Kind { Gain, Maybe, Min, Cap }

    /** The offer of a text with one code. */
    private fun offer(text: String): Discount {
        val money = money(text)
        val gain = money.firstOrNull { it.kind == Kind.Gain }
        val percents = percents(text)
        val percent = percents.maxByOrNull { it.first }
        val amount = gain ?: money.firstOrNull { it.kind == Kind.Maybe }.takeIf { percent == null }
        val showPercent = amount == null && percent != null
        return Discount(
            code = "",
            amountRials = amount?.rials,
            percent = percent?.first.takeIf { showPercent },
            upTo = if (showPercent) percent.second else amount?.upTo == true,
            capRials = money.firstOrNull { it.kind == Kind.Cap }?.rials.takeIf { showPercent },
            minRials = money.firstOrNull { it.kind == Kind.Min }?.rials,
            uses = uses(text),
            freeDelivery = FREE_DELIVERY.containsMatchIn(text),
        )
    }

    /** The offer of one code among several: only what its own line says. */
    private fun offer(text: String, at: Int): Discount {
        val start = text.lastIndexOf('\n', at) + 1
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        return offer(text.substring(start, end)).copy(freeDelivery = false)
    }

    private fun money(text: String): List<Money> {
        // "2/000/000", "60،000" and "60,000" are one number.
        val t = THOUSANDS.replace(text.replace('،', ','), "").replace('\n', ' ')
        val instalments = INSTALMENTS.containsMatchIn(t)
        return MONEY.findAll(t).mapNotNull { m ->
            val (number, scale, currency) = m.destructured
            if (scale.isEmpty() && currency.isEmpty()) return@mapNotNull null
            val before = t.substring(maxOf(0, m.range.first - 30), m.range.first)
            val after = t.substring(m.range.last + 1).take(26)
            if (LOAN_AFTER.containsMatchIn(after) || instalments && CREDIT_AFTER.containsMatchIn(after) || PRIZE_BEFORE.containsMatchIn(before) || PRIZE_AFTER.containsMatchIn(after)) return@mapNotNull null
            val unit = when (scale) {
                "میلیون", "م" -> 1_000_000.0
                "هزار", "ه" -> 1_000.0
                else -> 1.0
            }
            val value = (number.replace('/', '.').toDoubleOrNull() ?: return@mapNotNull null) * unit * if (currency == "ریال") 1 else 10
            // Less than a thousand tomans is "160" of "160, 180 and 210 thousand", or no money at all.
            if (value < 10_000 || value > 1e12) return@mapNotNull null
            val kind = when {
                CAP_BEFORE.containsMatchIn(before) -> Kind.Cap
                MIN_BEFORE.containsMatchIn(before) -> Kind.Min
                GAIN_AFTER.containsMatchIn(after) || GAIN_BEFORE.containsMatchIn(before) -> Kind.Gain
                PRICE_BEFORE.containsMatchIn(before) || currency.isEmpty() && scale.length == 1 -> return@mapNotNull null
                else -> Kind.Maybe
            }
            Money(value.toLong(), kind, UP_TO_BEFORE.containsMatchIn(before))
        }.toList()
    }

    /** Percentages with whether each is "up to". */
    private fun percents(text: String): List<Pair<Int, Boolean>> = PERCENT.findAll(text).mapNotNull { m ->
        val value = m.groupValues[1].ifEmpty { m.groupValues[2] }.toInt()
        if (value !in 1..100) null else value to UP_TO_BEFORE.containsMatchIn(text.substring(maxOf(0, m.range.first - 8), m.range.first))
    }.toList()

    private fun uses(text: String): Int? = USES.find(text)?.let { m -> count(m.groupValues[1]) }?.takeIf { it in 1..100 }

    private fun count(word: String): Int? = word.toIntOrNull() ?: COUNT_WORDS[word]

    // ---------------------------------------------------------------- until when

    /** The last day the offer in [normalized] works, read against [sentAt]; null when it doesn't say, or says a day already past. */
    internal fun ends(normalized: String, sentAt: LocalDateTime): LocalDate? {
        val t = normalized.replace(SPACES, " ")
        val sentOn = sentAt.toLocalDate()
        return endOf(t, sentOn, sentAt.hour)?.takeIf { it >= sentOn && it <= sentOn.plusDays(MAX_DAYS) }
    }

    private fun endOf(t: String, sentOn: LocalDate, hour: Int): LocalDate? {
        val today = SolarHijri.of(sentOn)
        FULL_DATE.findAll(t).mapNotNull { m ->
            val (y, mo, d) = m.destructured
            if (y.startsWith("20")) dateOrNull(y.toInt(), mo.toInt(), d.toInt()) else SolarHijri.toDate(y.toInt(), mo.toInt(), d.toInt())
        }.maxOrNull()?.let { return it }
        DAY_MONTH.find(t)?.let { m ->
            val month = SolarHijri.MONTHS.indexOf(m.groupValues[2]) + 1
            val day = m.groupValues[1].toInt()
            SolarHijri.toDate(today.year, month, day)?.takeIf { it >= sentOn }?.let { return it }
            // "تا ۵ فروردین" in an Esfand text is next year. Further off, it's a day already past.
            return SolarHijri.toDate(today.year + 1, month, day)?.takeIf { it <= sentOn.plusDays(NEXT_YEAR_DAYS) }
        }
        LAST_DAYS.find(t)?.let { m -> count(m.groupValues[1])?.let { return sentOn.plusDays(it - 1L) } }
        FOR_DAYS.find(t)?.let { m ->
            val n = count(m.groupValues[1])?.toLong() ?: return@let
            return when (m.groupValues[2]) {
                "ساعت" -> sentOn.plusDays((n + 23) / 24)
                "روز" -> sentOn.plusDays(n)
                "هفته" -> sentOn.plusWeeks(n)
                else -> sentOn.plusMonths(n)
            }
        }
        END_OF.find(t)?.let { m ->
            return when (val word = m.groupValues[1]) {
                "هفته" -> sentOn.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY))
                "ماه" -> SolarHijri.endOf(today.year, today.month)
                "سال" -> SolarHijri.endOf(today.year, 12)
                else -> {
                    val month = SEASONS[word] ?: (SolarHijri.MONTHS.indexOf(word) + 1)
                    SolarHijri.endOf(if (month < today.month) today.year + 1 else today.year, month)
                }
            }
        }
        if (TOMORROW.containsMatchIn(t)) return sentOn.plusDays(1)
        // "Until 11 in the morning", sent in the evening, is the next one.
        MORNING.find(t)?.let { m -> return if (hour < m.groupValues[1].toInt()) sentOn else sentOn.plusDays(1) }
        if (TODAY.containsMatchIn(t)) return sentOn
        WEEKDAY.find(t)?.let { m ->
            val day = WEEKDAYS.getValue(m.groupValues[1].replace(" ", ""))
            return sentOn.with(TemporalAdjusters.nextOrSame(day))
        }
        return null
    }

    private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (e: java.time.DateTimeException) {
        null
    }

    /** Vowel marks, tatweel, and what makes a digit an emoji: never part of a word or code. */
    private fun isMark(c: Char) = c == 'ـ' || c in 'ً'..'ٟ' || c == 'ٰ' || c == '️' || c == '⃣'

    // ---------------------------------------------------------------- patterns
    // Over normalised text: lower case, ASCII digits, Persian letters, ZWNJ as a space. No \w or \b:
    // they mean ASCII on the JVM and Unicode on Android.

    private val HINTS = listOf("کد", "كد", "کُد", "کوپن", "كوپن", "تخفیف", "تخفيف", "PAY", "code", "coupon", "promo")

    private const val BLANK = '\u0000'
    private const val REACH = 60
    private const val REACH_PLURAL = 220
    private const val LETTERS_REACH = 26
    private const val SEPARATORS = ":=«\"("
    private const val AD_WITH_OFFER = 0.5f
    private const val AD_WITHOUT_OFFER = 0.8f

    /** An end further off than this was misread. */
    private const val MAX_DAYS = 400L

    private const val NEXT_YEAR_DAYS = 120L

    private const val L = "(?![\\p{L}\\p{M}])"
    private const val B = "(?<![\\p{L}\\p{M}])"
    private val SPACES = Regex("\\s+")

    private val OFFER = Regex(
        "تخفیف|هدیه|اعتبار|رایگان|🎁|%|درصد|کمتر پرداخت|ارزون|ارزان|اسنپ ?پی|دیجی ?پی|" +
            "(?<![a-z])(?:off|discount|coupon|promo|voucher|takhfif|darsad)(?![a-z])",
    )
    private val NAMED = Regex("$B(?:کد|کوپن|بن) ?(?:تخفیف|هدیه)|(?<![a-z])(?:promo ?code|discount code|coupon code|code ?takhfif)(?![a-z])")

    /** "کد: AB12CD", on the raw text: a code in capitals and digits, named on the spot. */
    private val DIRECT = Regex("کد[^\\p{L}\\p{N}:=\\n]{0,4}[:=]\\s*(?=[A-Z0-9-]*[A-Z])(?=[A-Z0-9-]*[0-9])[A-Z0-9-]{5,}")

    private val PLURAL = Regex("کد ?ها(?: ?ی)?")
    private val KEYWORD = Regex(
        "$B(?:کد ?ها(?: ?ی)?|کد ?تخفیف|کد ?هدیه|کد|کوپن)(?![\\u0620-\\u064A\\u066E-\\u06D3])|(?<![a-z])(?:promo ?code|code|coupon|promo)(?![a-z])",
    )

    /** After "کد": codes that are for something else. An invite code is the reader's to give away, not to use. */
    private val OTHER_CODE = Regex(
        "\\s*(?:ملی|پستی|رهگیری|پیگیری|دستوری|سفارش|تایید|ورود|فعال|یک ?بار|یکبار|امنیتی|معاملاتی|دسترسی|اشتراک|پرسنلی|" +
            "بورسی|شعبه|شبا|قبض|دو ?مرحله|رزرو|سفر|نوسازی|استعلام|اعتبار ?سنجی|معرف|دعوت|بیمه|otp)$L",
    )
    private val SENTENCE_END = Regex("[.!?؛;]")
    private val NOT_TEXT = Regex("https?://\\S+|www\\.\\S+|[a-z0-9._]+@\\S+|[a-z0-9-]+(?:\\.[a-z][a-z0-9-]*)+(?:/\\S*)?|[*#][0-9*#]+[*#]")
    private val TOKEN = Regex("(?<![A-Za-z0-9])[A-Za-z0-9](?:[A-Za-z0-9_]|-(?=[A-Za-z0-9]))+")
    private val NOT_CODES = setOf(
        "OTP", "VOLTE", "HD", "IMEI", "SMS", "APP", "ID", "PIN", "VIP", "NET", "OFF", "SIM", "USSD", "CODE", "QR", "LED", "TV", "PC",
        "IOS", "BLACK", "FRIDAY", "SALE-OFF", "AED", "USD", "GPS", "WI-FI", "URL", "PDF", "DVD", "COD",
    )
    private val MEASURE = Regex("[0-9]+(?:g|gb|mb|tb|k|m|x|d|cm|mm|ml|kg|h|am|pm|th|st|nd|rd)")

    private val NUMBER_GAP = Regex("\\s*(?:(?:تخفیف|هدیه|استفاده(?: از (?:اعتبار|هدیه|تخفیف))?|اختصاصی|ویژه|شما)\\s*|[^\\p{L}\\p{N}\\s:]\\s*)*:?\\s*")
    private val COUNTED = Regex("\\s*\\)?\\s*(?:%|[,./][0-9]|(?:تومانی?|تومنی?|ریالی?|میلیون|هزار|بار|سفر|امتیاز|سکه|درصد|نفر|روز|ساعت|گیگ|را به)$L)")
    private val END_DATE = Regex("(?:تا|انقضا|مهلت|اعتبار)[^0-9]{0,14}(?:1[34][0-9]{2}/|[0-9]{1,2} ?(?:${SolarHijri.MONTHS.joinToString("|")}))")
    private val GAIN = Regex("%|درصد|[0-9] ?(?:هزار|میلیون)? ?(?:تومان|تومن|ریال)")

    private val PAY_CODE = Regex("PAY[A-Z0-9]{2,7}")
    private val PAY_SERVICE = Regex("اسنپ ?پی|دیجی ?پی|snapp ?pay|digipay")
    private val AFTER_DISCOUNT = Regex("تخفیف\\s*:?\\s*$")
    private val IN_BRACKETS = Regex("(?:اسنپ|دیجی|ترب) ?پی\\s*\\($")

    private val THOUSANDS = Regex("(?<=[0-9])[,/.'](?=[0-9]{3}(?![0-9]))")
    private val MONEY = Regex("(?<![0-9./])([0-9]+(?:[./][0-9]{1,2})?) ?(میلیون|هزار|م|ه)?(?: ?-? ?(تومان|تومن|ریال|ت)(?:ی)?)?$L")

    /** Money to borrow, not money off. */
    private val LOAN_AFTER = Regex("^ ?(?:(?:از (?:\\p{L}+ ){1,2})?اعتبار ?(?:خرید )?(?:[0-9]|قسط|بدون)|وام|تسهیلات)")
    private val CREDIT_AFTER = Regex("^ ?(?:از (?:\\p{L}+ ){1,2})?اعتبار")
    private val INSTALMENTS = Regex("قسط|اقساط")
    private val PRIZE_BEFORE = Regex("(?:جایزه|جوایز|شانس|برنده|قرعه ?کشی)[^0-9]{0,14}$")
    private val PRIZE_AFTER = Regex("^ ?(?:جایزه|جوایز|وام)")
    private val CAP_BEFORE = Regex("سقف ?:? ?$")
    private val MIN_BEFORE = Regex("(?:خرید|سفارش|سبد|کف|حداقل|بالای)(?:(?!تخفیف|هدیه|$B(?:تا|با)$L)[^0-9]){0,14}$")
    private val GAIN_AFTER = Regex("^ ?(?:[-+➕]|تخفیف|هدیه|اعتبار|به اعتبار|ارزون|ارزان|کمتر|off|🎁|شارژ هدیه|(?:روی|از) )")
    private val GAIN_BEFORE = Regex("(?:تخفیف|هدیه|اعتبار هدیه|کد هدیه)(?: تا)? ?:? ?$")
    private val PRICE_BEFORE = Regex("(?:قیمت|فقط|ماهی|ماهانه|قسط|از) ?:? ?$")
    private val UP_TO_BEFORE = Regex("$B(?:تا|up to) ?-?%? ?$")
    private val PERCENT = Regex("(?<![0-9])([0-9]{1,3}) ?(?:%|درصد)|% ?-?([0-9]{1,3})(?![0-9])")
    private val FREE_DELIVERY = Regex("(?:ارسال|تحویل) ?(?:کاملا )?رایگان|free (?:delivery|shipping)")
    private val COUNT_WORDS = mapOf("یک" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "پنج" to 5, "ده" to 10)
    private val N = "([0-9]{1,3}|${COUNT_WORDS.keys.joinToString("|")})"
    private val USES = Regex("(?<![0-9\\p{L}])$N ?بار ?(?:مصرف|قابل)")

    private val MONTH_NAMES = SolarHijri.MONTHS.joinToString("|")
    private val SEASONS = mapOf("بهار" to 3, "تابستان" to 6, "تابستون" to 6, "پاییز" to 9, "زمستان" to 12, "زمستون" to 12)
    private val WEEKDAYS = mapOf(
        "چهارشنبه" to DayOfWeek.WEDNESDAY, "پنجشنبه" to DayOfWeek.THURSDAY, "یکشنبه" to DayOfWeek.SUNDAY, "دوشنبه" to DayOfWeek.MONDAY,
        "سهشنبه" to DayOfWeek.TUESDAY, "شنبه" to DayOfWeek.SATURDAY, "جمعه" to DayOfWeek.FRIDAY,
    )
    private const val UNTIL = "$B(?:تا|الی|لغایت)"
    private const val LAST = "(?:پایان|اخر|اخرین روز|انتهای)"
    private val FULL_DATE = Regex("(?<![0-9/])(1[34][0-9]{2}|20[0-9]{2})[/.-]([0-9]{1,2})[/.-]([0-9]{1,2})(?![0-9])")
    private val DAY_MONTH = Regex("(?:$UNTIL|مهلت|اعتبار|انقضا)[^0-9]{0,22}([0-9]{1,2}) ?(?:ام )?($MONTH_NAMES)$L")
    private val LAST_DAYS = Regex("(?<![0-9\\p{L}])$N روز (?:پایانی|اخر)$L")
    private val FOR_DAYS = Regex("$B(?:اعتبار|مهلت|فقط|تا|مدت|فرصت)[^0-9]{0,16}?(?<![0-9\\p{L}])$N ?(ساعت|روز|هفته|ماه)$L")
    private val END_OF = Regex("$UNTIL $LAST (?:این )?(هفته|ماه|سال|${SEASONS.keys.joinToString("|")}|$MONTH_NAMES)$L")
    private val TOMORROW = Regex("$UNTIL (?:$LAST )?فردا$L|امروز و فردا")
    private val TODAY = Regex(
        "$UNTIL ?(?:$LAST )?(?:امشب|شب|امروز)$L|فقط ?(?:همین )?(?:امروز|امشب)$L|$UNTIL (?:ساعت )?[0-9]{1,2}(?::[0-9]{2})? ?(?:ظهر|عصر|شب|امشب)$L",
    )
    private val MORNING = Regex("$UNTIL (?:ساعت )?([0-9]{1,2})(?::[0-9]{2})? ?صبح$L")
    private val WEEKDAY = Regex("$UNTIL (?:$LAST )?(?:روز )?(چهار ?شنبه|پنج ?شنبه|یک ?شنبه|دو ?شنبه|سه ?شنبه|شنبه|جمعه)$L")
}
