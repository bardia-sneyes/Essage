package com.essage.core.otp

/**
 * Finds one-time codes in SMS bodies.
 *
 * Pure heuristics, no I/O, no allocation-heavy work: the body is normalised once (digits of any
 * script to ASCII, lower case, Arabic/Persian letter variants unified) into a string of the
 * **same length**, so every index found in the normalised text is also an index into the
 * original body. Candidates (4..8 digit runs, "482 913"/"482-913" groups, upper-case
 * alphanumeric codes) are scored by their distance to OTP keywords in many languages, then
 * penalised for looking like money, dates, years, phone numbers, account/order/tracking
 * references, URLs and promo codes.
 */
object OtpDetector {

    /** Callers show the OTP popup when [OtpMatch.confidence] is at least this. */
    const val POPUP_THRESHOLD = 0.6f

    /** Below this nothing is returned at all. */
    private const val MIN_RESULT = 0.3f

    /**
     * The code in [body], or null. [rule] is what the user said about this sender: [SenderOtpRule.Never]
     * finds nothing, [SenderOtpRule.Pick] takes the number they chose (full confidence).
     */
    fun detect(body: String, sender: String? = null, rule: SenderOtpRule? = null): OtpMatch? {
        if (body.length < 4) return null
        when (rule) {
            null -> Unit
            SenderOtpRule.Never -> return null
            is SenderOtpRule.Pick -> SenderRules.pick(rule, numbers(body))?.let { return it }
        }
        val text = normalize(body)
        // the digit scan is cheap, the keyword regexes are not: skip them for bodies with no candidate
        val candidates = findCandidates(body, text)
        if (candidates.isEmpty()) return null
        val keywords = findKeywords(text)
        val numbered = candidates.filter { it.kind != Kind.ALNUM }.sortedBy { it.start }

        val dateSpans = DATE.findAll(text).map { it.range }.toList()
        val urlSpans = URL.findAll(text).map { it.range }.toList()
        val promo = keywords.isNotEmpty() && looksPromotional(text)
        val senderBonus = senderBonus(sender)

        var best: OtpMatch? = null
        for (c in candidates) {
            val score = score(c, text, keywords, numbered, dateSpans, urlSpans, promo) ?: continue
            val total = (score + senderBonus).coerceIn(0f, 1f)
            if (best == null || total > best.confidence) {
                best = OtpMatch(c.code, total, c.start, c.end)
            }
        }
        return best?.takeIf { it.confidence >= MIN_RESULT }
    }

    /**
     * Every number in [body] the user could mean by "the code", in reading order: runs of
     * 3..10 digits (any script) that are not glued to letters. Each match indexes into [body].
     */
    fun numbers(body: String): List<OtpMatch> {
        val text = normalize(body)
        val out = ArrayList<OtpMatch>()
        var i = 0
        while (i < text.length) {
            if (!isAsciiAlnum(text[i])) { i++; continue }
            var j = i
            while (j < text.length && isAsciiAlnum(text[j])) j++
            if (j - i in 3..10 && (i until j).all { text[it] in '0'..'9' }) {
                out.add(OtpMatch(text.substring(i, j), 0f, i, j))
            }
            i = j
        }
        return out
    }

    // ---------------------------------------------------------------- normalisation

    /**
     * Same-length normalisation: digits -> ASCII, lower case, unified Arabic-script letters, and
     * separators (Arabic comma, zero-width and bidi controls) turned into spaces. Tatweel and
     * harakat are kept here (the length must not change) and skipped by the keyword search instead.
     */
    internal fun normalize(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) {
            val c = s[i]
            out[i] = when {
                c in '0'..'9' -> c
                Character.isDigit(c) -> '0' + Character.digit(c, 10)
                else -> when (c.code) {
                    0x066B -> '.' // Arabic decimal separator
                    0x066C -> ',' // Arabic thousands separator
                    0x066A -> '%' // Arabic percent sign
                    0xFF1A -> ':' // full-width colon
                    // nbsp, zero-width spaces/joiners, Arabic comma, bidi controls and thin spaces
                    0x00A0, 0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0x202F, 0x2009, 0x060C, 0x061C,
                    0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069 -> ' '
                    0x2010, 0x2011, 0x2012, 0x2013, 0x2014, 0x2212 -> '-' // dash variants
                    0x064A, 0x0649 -> Char(0x06CC) // Arabic yeh / alef maksura -> Persian yeh
                    0x0643 -> Char(0x06A9) // Arabic kaf -> Persian keheh
                    0x0623, 0x0625, 0x0622 -> Char(0x0627) // hamza/madda alef -> bare alef
                    else -> c.lowercaseChar()
                }
            }
        }
        return String(out)
    }

    // ---------------------------------------------------------------- keywords

    private enum class Mode { WORD, PREFIX, SUB }

    private class Keyword(val id: Int, val regex: Regex, val weight: Float)

    private class KwHit(val start: Int, val end: Int, val weight: Float)

    private const val STRONG = 1.0f
    private const val MEDIUM = 0.8f
    private const val PIN = 0.75f
    private const val SOFT = 0.65f
    private const val WEAK = 0.6f

    /** Keywords with the first character of each, so the search only tries those that can start at a position. */
    private class KeywordTable(val all: List<Keyword>, val byFirst: Map<Char, List<Keyword>>)

    private val KEYWORDS: KeywordTable = buildList<Pair<Keyword, Char>> {
        fun k(weight: Float, mode: Mode?, vararg words: String) {
            for (w in words) add(Keyword(size, keywordRegex(normalize(w), mode), weight) to normalize(w).first())
        }
        // English
        k(STRONG, null, "otp", "one-time", "one time password", "one-time password", "one time code",
            "one-time code", "one time pin", "one-time pin", "verification code", "verification pin",
            "security code", "login code", "log-in code", "sign-in code", "signin code", "sign in code",
            "authentication code", "auth code", "authorization code", "confirmation code", "access code",
            "activation code", "2fa", "2-step", "two-factor", "two factor", "passcode", "pass code",
            "verify code", "validation code", "secret code", "transaction code", "approval code",
            "single-use code", "temporary code", "temporary password", "reset code", "password reset code")
        k(STRONG, null, "3d secure", "secure code", "mtan", "sms-tan", "smstan", "pushtan", "tan-nummer", "chiptan")
        k(MEDIUM, null, "code", "codes", "tan")
        k(PIN, null, "pin")
        k(SOFT, null, "password", "verification", "authentication")
        k(WEAK, null, "verify", "authenticate", "authorize", "authorise", "approve", "confirm", "login",
            "log in", "sign in", "sign-in", "anmeldung", "anmelden")
        // Persian
        k(STRONG, null, "رمز یکبار مصرف", "رمز یک بار مصرف", "رمز یکبارمصرف", "رمز پویا", "رمز دوم پویا",
            "کد تایید", "کد تأیید", "کدتایید", "کد فعال سازی", "کد فعالسازی", "کد ورود", "کد امنیتی",
            "کد اعتبارسنجی", "کد احراز هویت", "رمز موقت", "کد یکبار مصرف")
        k(MEDIUM, Mode.WORD, "کد", "کدتان", "کد شما")
        k(PIN, Mode.PREFIX, "رمز")
        k(SOFT, null, "رمز عبور", "رمزعبور", "پسورد", "تایید", "تأیید")
        // Arabic (normalised: ك->ک, ي->ی)
        k(STRONG, null, "رمز التحقق", "كود التحقق", "رمز التفعيل", "كود التفعيل", "رمز الدخول",
            "كلمة المرور لمرة واحدة", "رمز التأكيد", "كود التأكيد", "الرمز السري المؤقت", "رمز التحقق الخاص",
            "رمز المرور لمرة واحدة", "رمز لمرة واحدة", "كلمة السر لمرة واحدة")
        k(MEDIUM, null, "كود", "الكود", "كودك", "رمزك", "الرمز")
        k(SOFT, null, "كلمة المرور", "كلمة السر", "التحقق")
        // Hindi
        k(STRONG, null, "ओटीपी", "सत्यापन कोड", "वन टाइम पासवर्ड", "वेरिफिकेशन कोड")
        k(MEDIUM, null, "कोड")
        k(PIN, null, "पिन")
        k(SOFT, null, "सत्यापन", "पासवर्ड")
        // Spanish / Portuguese
        k(STRONG, null, "código de verificación", "codigo de verificacion", "código de seguridad",
            "codigo de seguridad", "código de acceso", "código de confirmación", "código de activación",
            "clave de un solo uso", "contraseña de un solo uso", "clave dinámica", "clave temporal",
            "código de verificação", "codigo de verificacao", "código de segurança", "código de confirmação",
            "código de acesso", "código de ativação", "senha temporária", "token")
        k(MEDIUM, null, "código", "codigo", "códigos")
        k(PIN, null, "clave", "senha")
        k(SOFT, null, "contraseña", "verificación", "verificação")
        // French
        k(STRONG, null, "code de vérification", "code de verification", "code de sécurité",
            "code de confirmation", "code d'activation", "code de connexion", "code à usage unique",
            "mot de passe à usage unique", "code d'accès", "code temporaire")
        k(SOFT, null, "vérification", "mot de passe")
        // German
        k(STRONG, null, "bestätigungscode", "sicherheitscode", "verifizierungscode", "anmeldecode",
            "aktivierungscode", "einmalpasswort", "einmalcode", "einmal-code", "freigabecode", "zugangscode",
            "prüfcode")
        k(SOFT, null, "bestätigung", "passwort", "kennwort", "verifizierung")
        // Italian / Dutch
        k(STRONG, null, "codice di verifica", "codice di sicurezza", "verificatiecode", "beveiligingscode")
        k(MEDIUM, null, "codice")
        // Russian / Ukrainian
        k(STRONG, null, "код подтверждения", "одноразовый пароль", "одноразовый код", "код доступа",
            "код для входа", "код верификации", "проверочный код", "код підтвердження")
        k(MEDIUM, Mode.PREFIX, "код")
        k(SOFT, Mode.PREFIX, "пароль", "подтвержд")
        // Turkish
        k(STRONG, Mode.PREFIX, "doğrulama kod", "dogrulama kod", "tek kullanımlık şifre",
            "tek kullanimlik sifre", "onay kod", "giriş şifre", "giris sifre", "giriş kod", "güvenlik kod", "aktivasyon kod")
        k(MEDIUM, Mode.PREFIX, "kodunuz", "kodu", "kod")
        k(SOFT, Mode.PREFIX, "şifre", "sifre", "doğrulama", "dogrulama")
        // Indonesian / Malay
        k(STRONG, null, "kode otp", "kode verifikasi", "kode rahasia", "kode keamanan", "kode akses",
            "kod pengesahan", "kod keselamatan")
        k(MEDIUM, Mode.PREFIX, "kode")
        k(SOFT, null, "verifikasi", "sandi", "kata sandi")
        // Chinese / Japanese / Korean
        k(STRONG, null, "验证码", "驗證碼", "校验码", "校驗碼", "动态码", "動態碼", "动态密码", "動態密碼",
            "确认码", "確認碼", "认证码", "認證碼", "安全码", "登录码", "登入碼", "授权码",
            "認証コード", "確認コード", "認証番号", "確認番号", "ワンタイムパスワード",
            "인증번호", "인증 번호", "인증코드", "인증 코드", "확인 코드", "보안코드")
        k(SOFT, null, "密码", "密碼", "口令", "暗証番号", "コード")
    }.let { entries ->
        KeywordTable(entries.map { it.first }, entries.groupBy({ it.second }, { it.first }))
    }

    private fun keywordRegex(word: String, mode: Mode?): Regex {
        val resolved = mode ?: when {
            word.any { isNonSpacedScript(it) } -> Mode.SUB
            word.any { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.ARABIC } -> Mode.PREFIX
            else -> Mode.WORD
        }
        // Persian and Arabic writers run words together or split them with a ZWNJ (a space once normalised).
        val arabic = word.any { Character.UnicodeBlock.of(it) == Character.UnicodeBlock.ARABIC }
        val body = word.split(' ').joinToString(if (arabic) "[\\s\\-]*" else "[\\s\\-]+") { Regex.escape(it) }
        val left = if (resolved == Mode.SUB) "" else "(?<![\\p{L}\\p{M}])"
        val right = if (resolved == Mode.WORD) "(?![\\p{L}\\p{M}])" else ""
        return Regex(left + body + right)
    }

    private fun isNonSpacedScript(c: Char): Boolean {
        val block = Character.UnicodeBlock.of(c)
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS ||
            block == Character.UnicodeBlock.HIRAGANA ||
            block == Character.UnicodeBlock.KATAKANA ||
            block == Character.UnicodeBlock.HANGUL_SYLLABLES ||
            block == Character.UnicodeBlock.DEVANAGARI
    }

    /** Phrases where an OTP keyword means something else ("promo code", "zip code"). */
    private val KEYWORD_EXCLUSIONS = Regex(
        "(?<![\\p{L}])(promo|coupon|discount|voucher|referral|invite|gift|redeem|zip|postal|post|area|country|without|بدون|send|ارسال|" +
            "qr|bar|dress|gate|door|lock|locker|alarm|garage|wifi|wi-fi|building|entry|safe|source|error|status|reason|product|item|tracking|booking|confirmation number|" +
            "promotional|offer|cupón|cupom|gutschein|rabatt|indirim|kupon|promosyon|промокод|کد تخفیف|کد هدیه|" +
            "کد رزرو|کد سفر|کد پستی|کد ملی|کد رهگیری|کد پیگیری|کد سفارش|کد معرف|کد اشتراک|كود الخصم|كود الخصم|كوبون|" +
            "رمز البريد|优惠|邮编|兑换|取件|取货)" +
            "[\\s\\-]?(code|codes|código|codigo|code|kode|kod|codice|کد|كود)?(?![\\p{L}])|promocode|pincode|" +
            "کد شهر|کد شهرستان|کد منطقه|کد تلفن|" +
        "barcode|postcode|zipcode|kode pos|kod pos|código postal|codigo postal|code postal|posta kodu|почтовый индекс|取件码|取货码|兑换码|优惠码|邀请码|提货码"
    )

    /** Tatweel and the Arabic vowel marks: they do not change the word, so keyword matching skips them. */
    private fun isIgnorableMark(c: Char) = c == '\u0640' || c in '\u064B'..'\u065F' || c == '\u0670'

    /**
     * Every keyword occurrence, ordered like running each keyword's regex over the text in turn
     * (keyword order, then position). Only the keywords whose first character sits at a position are
     * tried there, and occurrences of one keyword never overlap, exactly as `findAll` would give.
     */
    private fun findKeywords(text: String): List<KwHit> {
        // Tatweel/harakat are cut out for matching and the hits mapped back to the original indices.
        val marked = text.any(::isIgnorableMark)
        var index: IntArray? = null
        val search = if (marked) {
            val sb = StringBuilder(text.length)
            val map = IntArray(text.length)
            for (i in text.indices) {
                if (isIgnorableMark(text[i])) continue
                map[sb.length] = i
                sb.append(text[i])
            }
            index = map
            sb.toString()
        } else {
            text
        }
        val table = KEYWORDS
        val found = ArrayList<Pair<Keyword, IntRange>>()
        val lastEnd = IntArray(table.all.size)
        for (p in search.indices) {
            val candidates = table.byFirst[search[p]] ?: continue
            for (kw in candidates) {
                if (p < lastEnd[kw.id]) continue
                val m = kw.regex.matchAt(search, p) ?: continue
                lastEnd[kw.id] = m.range.last + 1
                found.add(kw to m.range)
            }
        }
        if (found.isEmpty()) return emptyList()
        val excluded = KEYWORD_EXCLUSIONS.findAll(search).map { it.range }.toList()
        found.sortWith(compareBy({ it.first.id }, { it.second.first }))
        val hits = ArrayList<KwHit>(found.size)
        for ((kw, r) in found) {
            if (excluded.any { it.first <= r.first && r.last <= it.last }) continue
            val start = index?.get(r.first) ?: r.first
            val end = (index?.get(r.last) ?: r.last) + 1
            hits.add(KwHit(start, end, kw.weight))
        }
        return hits
    }

    // ---------------------------------------------------------------- candidates

    private enum class Kind { DIGITS, GROUPED, ALNUM }

    private class Cand(val start: Int, val end: Int, val code: String, val kind: Kind)

    private fun isAsciiAlnum(c: Char) = c in '0'..'9' || c in 'a'..'z'

    private val LETTER_PREFIXES = setOf("otp", "code", "pin", "tan", "g", "kod", "kode", "код")

    private fun findCandidates(body: String, text: String): List<Cand> {
        val out = ArrayList<Cand>()
        val digitRuns = ArrayList<IntRange>() // all pure digit runs not glued to latin letters
        var i = 0
        val n = text.length
        while (i < n) {
            if (!isAsciiAlnum(text[i])) { i++; continue }
            var j = i
            while (j < n && isAsciiAlnum(text[j])) j++
            val run = text.substring(i, j)
            val digits = run.count { it.isDigit() }
            when {
                digits == run.length -> {
                    digitRuns.add(i until j)
                    if (run.length in 4..8) out.add(Cand(i, j, run, Kind.DIGITS))
                }
                digits > 0 -> {
                    val lead = run.takeWhile { !it.isDigit() }
                    val rest = run.substring(lead.length)
                    if (lead in LETTER_PREFIXES && rest.all { it.isDigit() } && rest.length in 4..8) {
                        out.add(Cand(i + lead.length, j, rest, Kind.DIGITS))
                    } else if (run.length in 4..8 && run.length - digits >= 1 && !run.startsWith("x")) {
                        val original = body.substring(i, j)
                        if (original.none { it.isLowerCase() }) out.add(Cand(i, j, original, Kind.ALNUM))
                    }
                }
            }
            i = j
        }
        // "482 913", "482-913", "4829 1374"
        for (k in 0 until digitRuns.size - 1) {
            val a = digitRuns[k]
            val b = digitRuns[k + 1]
            val la = a.last - a.first + 1
            val lb = b.last - b.first + 1
            if (la !in 2..4 || lb !in 2..4 || maxOf(la, lb) < 3 || b.first - a.last != 2) continue
            if (text[a.last + 1] != ' ' && text[a.last + 1] != '-') continue
            if (la + lb !in 6..8) continue
            if (k > 0 && digitRuns[k - 1].last == a.first - 2 && text[a.first - 1] in " -") continue
            if (k + 2 < digitRuns.size && digitRuns[k + 2].first == b.last + 2 && text[b.last + 1] in " -") continue
            if (a.first > 0 && text[a.first - 1] == '+') continue
            out.add(Cand(a.first, b.last + 1, text.substring(a) + text.substring(b), Kind.GROUPED))
        }
        return out
    }

    // ---------------------------------------------------------------- scoring

    private val DATE = Regex("(?<![0-9])\\d{1,4}[./\\-]\\d{1,2}[./\\-]\\d{1,4}(?![0-9])|(?<![0-9])\\d{1,2}:\\d{2}(:\\d{2})?(?![0-9])")

    private const val TLDS = "com|net|org|io|ir|in|me|ly|co|app|link|gl|to|de|ru|tr|id|cn|uk|us|info|biz|xyz"

    // The TLD must end the host ("123456.Use it" is not "123456.us") and a host of only digits is not
    // a URL ("123456.us" after a code).
    private val URL = Regex(
        "(https?://|www\\.)\\S+|(?<![@\\p{L}0-9])(?![0-9.\\-]+\\.($TLDS)(?![\\p{L}0-9\\-]))" +
            "[a-z0-9\\-]+(\\.[a-z0-9\\-]+)*\\.($TLDS)(?![\\p{L}0-9\\-])(/\\S*)?"
    )

    /** "50%", or "%50" as Persian ads often write it; never the "%20" of a link. */
    private val PROMO_PERCENT = Regex("\\d\\s?%(?![a-z0-9])|(?<![\\p{L}\\p{N}/=._\\-])%\\s?\\d")

    /**
     * An offer in a Persian text. Looser than [looksPromotional], for codes with Latin letters: an
     * Iranian login code is digits, so letters next to any of these are a discount code.
     */
    private val PERSIAN_OFFER = Regex(
        "(?<![\\p{L}])(تخفیف|هدیه|رایگان|درصد|ارزون|ارزان|قسط|اقساط|جایزه|جشنواره|حراج|تومان|تومن|ریال|خرید|سفارش|اشتراک)"
    )

    /** A percentage counts in Persian only: elsewhere login codes do have letters, and "100%" is no offer. */
    private fun persianOffer(text: String): Boolean =
        PERSIAN_OFFER.containsMatchIn(text) || ("کد" in text && PROMO_PERCENT.containsMatchIn(text))

    /** Marketing words. Several are everyday words ("save", "offer", "deal"), so one of them proves nothing. */
    private val PROMO_WORD = Regex(
        "(?<![\\p{L}])(off|discount|sale|coupon|promo|promotion|voucher|cashback|offer|deal|save|" +
            "descuento|oferta|desconto|promoção|réduction|remise|soldes|rabatt|angebot|indirim|kampanya|" +
            "diskon|potongan|скидк\\p{L}*|акци\\p{L}*|تخفیف|جشنواره|خصم|عرض|تخفيض|优惠|折扣|छूट|ऑफर)(?![\\p{L}])"
    )

    /** A price in the text: a currency sign or code touching a number. */
    private val PROMO_MONEY = Regex(
        "[$€£₹﷼]\\s?\\d|\\d[\\d.,]*\\s?(?:[$€£₹﷼]|(?:usd|eur|gbp|inr|rs|aed|sar|irr|rials?|toman|(?:(?:هزار|میلیون) ?)?(?:تومان|تومن|ریال)|دلار)ی?(?![\\p{L}]))"
    )

    /**
     * Whether [text] (normalised) is marketing, which makes a bare "code" in it more likely a promo
     * code than a one-time code: a percentage, or a price next to a marketing word, or two different
     * marketing words. One everyday word ("offer", "save") alone is not enough.
     */
    internal fun looksPromotional(text: String): Boolean {
        if (PROMO_PERCENT.containsMatchIn(text)) return true
        var first: String? = null
        for (m in PROMO_WORD.findAll(text)) {
            val word = m.value
            if (first == null) first = word else if (word != first) return true
        }
        return first != null && PROMO_MONEY.containsMatchIn(text)
    }

    private val CURRENCY_BEFORE = Regex(
        "(\\$|€|£|₹|¥|₽|₺|﷼|₦|₩|元|円|(?<![\\p{L}])(rs\\.?|inr|usd|eur|gbp|aed|sar|irr|irt|rial|rials|ریال|تومان|" +
            "تومن|toman|rub|руб\\.?|ngn|kes|tl|try|rp\\.?|idr|rm|myr|egp|درهم|ر\\.س|د\\.ا|dh|mxn|brl|r\\$|cad|aud|chf|" +
            "pkr|bdt|lkr|amt|amount|مبلغ|sum|сумма|tutar|jumlah|montant|betrag|monto|valor|金额|राशि))\\s*$"
    )
    private val CURRENCY_AFTER = Regex(
        "^\\s*(\\$|€|£|₹|¥|₽|₺|﷼|元|円|/-|(?:هزار|میلیون)?\\s?(?:تومانی?|تومنی?|ریالی?)(?![\\p{L}])|(rs|inr|usd|eur|gbp|aed|sar|irr|irt|rial|rials|ریال|تومان|تومن|toman|" +
            "rub|руб|руб\\.|рублей|ngn|tl|try|lira|idr|rupiah|myr|egp|درهم|dollars?|euros?|pounds?|rupees?|" +
            "dirhams?|riyals?|pesos?|reais|yuan|块|万|千)(?![\\p{L}]))"
    )
    private val UNIT_AFTER = Regex(
        "^\\s*(%|kg|km|gb|mb|tb|mah|ml|mm|cm|sqft|pcs|items?|points?|pts|miles|steps|kcal|calories|followers|" +
            "views|likes|people|units|persons|guests|km/h|mph|hp|cc|w|kw|kwh|sq|m2|ft|lbs?|g|mg|امتیاز|نفر|متر|" +
            "شخص|نقطة|баллов|бонус\\p{L}*|шт|puan|poin|points|امتیازی|بار مصرف|次|人|分|个|元|位)(?![\\p{L}])"
    )

    /** Words that, right before a number, mean it is not a code. */
    private val NEGATIVE_BEFORE = Regex(
        "(?<![\\p{L}])(order|orders|order id|order no|ref|refno|reference|tracking|track|awb|shipment|parcel|" +
            "package|consignment|account|a/c|acct|ac|card|ending|ends with|ending in|ending with|last|invoice|" +
            "bill|ticket|booking|pnr|flight|txn id|txnid|transaction id|utr|rrn|id|no\\.?|nr\\.?|number|num|" +
            "balance|bal|avl bal|policy|customer|member|membership|room|flat|apt|unit|house|floor|gate|seat|" +
            "bus|train|route|ext|extension|call|tel|phone|mobile|contact|dial|reply|send|text|sms to|stop|" +
            "chassis|vehicle|model|version|year|case|claim|complaint|request|application|serial|imei|batch|" +
            "lot|bay|platform|code postal|zip|pincode|plot|block|street|road|st\\.?|ave|suite|po box|box|" +
            "شماره|حساب|کارت|سفارش|پیگیری|مرجع|مانده|رهگیری|بسته|مرسوله|قبض|اشتراک|پلاک|واحد|سال|" +
            "تماس|تلفن|تلفن گویا|پشتیبانی|واتساپ|داخلی|" +
            "بطاقة|طلب|طلبك|حسابك|الحساب|البطاقة|رقم|الرقم|الشحنة|فاتورة|" +
            "заказ\\p{L}*|сч[её]т\\p{L}*|карт\\p{L}*|номер\\p{L}*|посылк\\p{L}*|трек\\p{L}*|" +
            "pedido|número|numero|cuenta|tarjeta|conta|cartão|cartao|encomenda|seguimiento|rastreio|" +
            "commande|compte|carte|numéro|colis|bestellung|konto|karte|nummer|sendung|kundennummer|" +
            "sipariş\\p{L}*|siparis\\p{L}*|hesab?\\p{L}*|kart\\p{L}*|takip|kargo\\p{L}*|" +
            "pesanan|rekening|kartu|resi|nomor|no\\. resi|tagihan|" +
            "订单|订单号|尾号|账户|账号|卡号|单号|运单|快递|房间|號|号|" +
            "खाता|ऑर्डर|कार्ड|संख्या|नंबर)" +
            "[\\s:#.\\-№]*(no\\.?|number|num|id|#|№)?[\\s:#.\\-№]*$"
    )

    private val GLUE_BEFORE = Regex("(:|=|(?<![\\p{L}])(lautet|is|es|est|ist|é|e|adalah|ialah|är|er|هو|هي|است|:|是|为|為|は|는|은|—|-))\\s*$")
    private val USE_BEFORE = Regex(
        "(?<![\\p{L}])(use|enter|type|input|utilisez|saisissez|entrez|usa|use o|ingresa|introduce|digite|" +
            "insira|geben sie|verwenden sie|введите|используйте|gunakan|masukkan|girin|kullanın|" +
            "وارد کنید|أدخل|استخدم|दर्ज करें|输入|請輸入|请输入)\\s*:?\\s*$"
    )
    private val IS_YOUR_AFTER = Regex(
        "^\\s*(is your|is the|est votre|est ton|ist ihr|ist dein|es tu|es su|é o seu|é seu|adalah|merupakan|" +
            "это ваш|— ваш|- ваш|هو رمز|هو كود|کد|رمز|是你的|是您的|为您的|is je|är din)"
    )

    private val YEAR_CONTEXT = Regex(
        "(?<![\\p{L}])(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec|january|february|march|april|june|" +
            "july|august|september|october|november|december|year|since|until|till|ene|abr|ago|" +
            "dic|janv|févr|avr|mai|juin|juil|août|déc|januar|februar|märz|juni|juli|oktober|dezember|" +
            "января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря|год\\p{L}*|" +
            "ocak|şubat|mart|nisan|mayıs|haziran|temmuz|ağustos|eylül|ekim|kasım|aralık|" +
            "januari|februari|maret|mei|juni|juli|agustus|oktober|desember|tahun|año|ano|année|jahr|yıl|" +
            "سال|عام|فروردین|اردیبهشت|خرداد|تیر|مرداد|شهریور|مهر|آبان|آذر|دی|بهمن|اسفند)(?![\\p{L}])|年"
    )

    private fun proximity(gap: Int): Float = when {
        gap <= 4 -> 1.0f
        gap <= 12 -> 0.95f
        gap <= 30 -> 0.88f
        gap <= 50 -> 0.75f
        gap <= 80 -> 0.6f
        gap <= 150 -> 0.45f
        else -> 0.35f
    }

    private val DISCLAIMER = Regex(
        "(?<![\\p{L}])(never|don't|do not|dont|not|share|no compartas|nunca|não compartilhe|ne partagez|" +
            "teilen sie|никому|не сообщайте|paylaşmayın|jangan|勿|لا تشارك|به کسی|نده|मत|न करें)"
    )

    private val SENTENCE_BREAK = Regex("(?<![\\s.][\\p{L}])[.!?]\\s|[。！？\\n]")

    /** Whether a number-like candidate (not alphanumeric) lies wholly inside [gapStart, gapEnd]; [numbered] is sorted by start. */
    private fun anyNumberWithin(numbered: List<Cand>, gapStart: Int, gapEnd: Int): Boolean {
        var lo = 0
        var hi = numbered.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (numbered[mid].start < gapStart) lo = mid + 1 else hi = mid
        }
        // A candidate starting at or after the gap's end cannot end inside it.
        while (lo < numbered.size && numbered[lo].start < gapEnd) {
            if (numbered[lo].end <= gapEnd) return true
            lo++
        }
        return false
    }

    private fun keywordScore(c: Cand, text: String, keywords: List<KwHit>, numbered: List<Cand>): Pair<Float, KwHit?> {
        var best = 0f
        var bestHit: KwHit? = null
        for (k in keywords) {
            if (k.start < c.end && c.start < k.end) continue
            val before = k.end <= c.start
            val gapStart = if (before) k.end else c.end
            val gapEnd = if (before) c.start else k.start
            val gap = gapEnd - gapStart
            var p = proximity(gap) * if (before) 1f else 0.95f
            // Later steps only lower p, except the glued case that lifts it to 0.8: skip hits that cannot win.
            if (k.weight * (if (before && gap > 1) maxOf(p, 0.8f) else p) <= best) continue
            if (gap > 1) {
                val gapText = text.substring(gapStart, gapEnd)
                val newSentence = SENTENCE_BREAK.containsMatchIn("$gapText ")
                if (newSentence) {
                    p *= 0.85f
                    // "Never share your code." followed by an unrelated number in the next sentence
                    if (before && DISCLAIMER.containsMatchIn(text.substring(maxOf(0, k.start - 25), k.start))) p *= 0.7f
                }
                if (anyNumberWithin(numbered, gapStart, gapEnd)) p *= 0.8f
                // "OTP for txn of INR 2,499.00 at SHOP on card ending 4402 is 739018": same sentence, glued
                if (before && !newSentence && GLUE_BEFORE.containsMatchIn(gapText)) p = maxOf(p, 0.8f)
            }
            val s = k.weight * p
            if (s > best) { best = s; bestHit = k }
        }
        return best to bestHit
    }

    private fun score(
        c: Cand,
        text: String,
        keywords: List<KwHit>,
        numbered: List<Cand>,
        dateSpans: List<IntRange>,
        urlSpans: List<IntRange>,
        promo: Boolean,
    ): Float? {
        val last = c.end - 1
        if (urlSpans.any { it.first <= last && c.start <= it.last }) return null
        if (dateSpans.any { it.first <= last && c.start <= it.last }) return null

        val (kw, hit) = keywordScore(c, text, keywords, numbered)
        if (c.kind == Kind.ALNUM && (kw < 0.75f || hit == null || hit.weight < MEDIUM)) return null
        if (c.kind == Kind.ALNUM && c.code.count { it.isDigit() } < 2 && kw < 0.9f) return null
        if (c.kind == Kind.ALNUM && hit!!.weight < STRONG && persianOffer(text)) return null

        val before = text.substring(maxOf(0, c.start - 40), c.start)
        val after = text.substring(c.end, minOf(text.length, c.end + 20))

        var s = 0.15f + 0.6f * kw
        s += when (c.code.length) { 6 -> 0.08f; 4, 5 -> 0.03f; else -> 0f }
        when (c.kind) {
            Kind.GROUPED -> s -= 0.03f
            Kind.ALNUM -> s -= 0.08f
            Kind.DIGITS -> {}
        }

        val webOtp = WEB_OTP.containsMatchIn(before)
        if (webOtp) s += 0.3f
        if (kw > 0f) {
            if (GLUE_BEFORE.containsMatchIn(before)) s += 0.05f
            // keyword right before the code ("code: 4821", "رمز پویا: ۴۸۲۹۱۳")
            if (hit != null && hit.end <= c.start && ANCHOR_GAP.matches(text.substring(hit.end, c.start))) s += 0.05f
            if (USE_BEFORE.containsMatchIn(before)) s += 0.12f
            if (IS_YOUR_AFTER.containsMatchIn(after)) s += 0.1f
            if (TO_ACTION_AFTER.containsMatchIn(after)) s += 0.07f
        }

        // ---- penalties
        val prev = text.getOrNull(c.start - 1)
        val prev2 = text.getOrNull(c.start - 2)
        val next = text.getOrNull(c.end)
        val next2 = text.getOrNull(c.end + 1)

        if (prev == '+') s -= 0.6f
        if (prev == '*' || (prev == 'x' && prev2 == 'x')) s -= 0.5f
        if (prev == '#' && !webOtp) s -= 0.3f
        if (prev == '№') s -= 0.3f
        if (CURRENCY_BEFORE.containsMatchIn(before) || CURRENCY_AFTER.containsMatchIn(after)) s -= 0.6f
        if (UNIT_AFTER.containsMatchIn(after)) s -= 0.4f
        if (STREET_AFTER.containsMatchIn(text.substring(c.end, minOf(text.length, c.end + 30)))) s -= 0.4f
        // decimals and thousands separators: 1,250 / 12500.00 / 1.250
        if (DECIMAL_AFTER.containsMatchIn(after)) s -= 0.5f
        if ((prev == '.' || prev == ',') && prev2 != null && prev2.isDigit()) s -= 0.5f
        // part of a longer spaced/dashed digit chain (phones, card numbers)
        if (c.kind == Kind.DIGITS) {
            if ((prev == ' ' || prev == '-' || prev == '/') && prev2 != null && prev2.isDigit()) s -= 0.35f
            if ((next == ' ' || next == '-' || next == '/') && next2 != null && next2.isDigit()) s -= 0.35f
        }
        // years
        if (c.kind == Kind.DIGITS && c.code.length == 4) {
            val y = c.code.toInt()
            if (y in 1900..2099) {
                val around = text.substring(maxOf(0, c.start - 15), minOf(text.length, c.end + 10))
                // a code right after a strong keyword ("code: 2031") is not a year
                val anchored = hit != null && hit.weight >= STRONG && hit.end <= c.start &&
                    ANCHOR_GAP.matches(text.substring(hit.end, c.start))
                s -= if (!anchored && YEAR_CONTEXT.containsMatchIn(around)) 0.45f else 0.1f
            }
        }
        // reference words right before the number, unless an OTP keyword sits in between
        val neg = NEGATIVE_BEFORE.find(before)
        if (neg != null) {
            val negEnd = c.start - before.length + neg.range.first
            val shielded = keywords.any { it.weight >= PIN && it.start >= negEnd && it.end <= c.start }
            if (!shielded) s -= 0.45f
        }
        // phone-ish: long digit run nearby with "call" etc. is handled by NEGATIVE_BEFORE
        if (promo && (hit == null || hit.weight < STRONG)) s -= 0.4f
        if (kw == 0f) s = minOf(s, 0.4f)
        return s
    }

    private val STREET_AFTER = Regex(
        "^\\s+(\\p{L}+\\s+){0,2}(st|street|ave|avenue|road|rd|blvd|boulevard|lane|ln|drive|dr|way|place|pl|" +
            "court|ct|strasse|straße|str|rue|calle|avenida|rua|sokak|cadde|caddesi|jl|jalan|خیابان|کوچه|شارع)(?![\\p{L}])"
    )

    private val ANCHOR_GAP = Regex("\\p{L}{0,4}\\s*[:=\\-]?\\s*")

    private val DECIMAL_AFTER = Regex("^([.,]\\d{2,3}(?![0-9])|\\.\\d(?![0-9]))")

    private val TO_ACTION_AFTER = Regex(
        "^\\s*(to|for|as) (verify|confirm|log|sign|approve|complete|authenticate|reset|access|activate|validate|finish)|" +
            "^\\s*(para|pour|zur|für|untuk|для|برای|لتأكید|لتاکید|için) ?\\p{L}*"
    )

    private val WEB_OTP = Regex("@[a-z0-9.\\-]+\\.[a-z]{2,}\\s+#$")

    private fun senderBonus(sender: String?): Float {
        if (sender.isNullOrBlank()) return 0f
        val s = sender.trim()
        val digits = s.count { it.isDigit() }
        return when {
            s.any { it.isLetter() } -> 0.03f // alphanumeric sender id (bank, service)
            digits in 3..6 -> 0.03f // short code
            else -> 0f
        }
    }
}
