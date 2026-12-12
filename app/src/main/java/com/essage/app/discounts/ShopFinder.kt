package com.essage.app.discounts

import com.essage.app.brands.BrandSender
import com.essage.app.brands.ListedBrand
import com.essage.core.intelligence.TextNormalizer
import com.essage.core.telephony.Brand

/** Where a code is used. Codes with the same [key] are drawn together. */
data class Shop(
    val key: String,
    val name: String,
    val brand: Brand? = null,
)

/**
 * Works out which shop a code is for. Mostly that is who sent it. But a wallet or phone company
 * sends codes for other shops, and one bulk number texts for many restaurants, so the text itself
 * is asked too. What can't be told apart stays under its sender.
 *
 * @param listed the businesses shown by name; empty with business names off.
 * @param show [ListedBrand] as the app shows it.
 */
class ShopFinder(listed: List<ListedBrand>, private val show: (ListedBrand) -> Brand) {

    private class Named(val brand: ListedBrand, val pattern: Regex, val length: Int)

    private val byId = listed.associateBy { it.id }

    /** Longest names first, so "Tapsi Food" isn't read as "Tapsi". */
    private val names: List<Named> = listed
        .filter { it.id !in EVERYDAY_WORDS }
        .flatMap { brand -> setOf(brand.fa, brand.en).map { brand to TextNormalizer.normalize(it).trim() } }
        .filter { (_, name) -> name.length >= MIN_NAME }
        .map { (brand, name) -> Named(brand, Regex(name.split(SPACES).joinToString(" ?", prefix = EDGE_BEFORE, postfix = EDGE_AFTER) { Regex.escape(it) }), name.length) }
        .sortedByDescending { it.length }

    /** The English names, found anywhere, even glued to a Persian word. */
    private val latin: List<Named> = listed.filter { it.id !in EVERYDAY_WORDS }
        .map { it to TextNormalizer.normalize(it.en).trim() }
        .filter { (_, name) -> name.length >= MIN_LATIN && name.all { it in 'a'..'z' || it == ' ' } }
        .map { (brand, name) -> Named(brand, Regex("(?<![a-z0-9@./-])" + Regex.escape(name) + "(?![a-z0-9.-])"), name.length) }
        .sortedByDescending { it.length }

    /**
     * @param sender the sender's address.
     * @param senderName how the app names the sender (a contact or listed business), or null when it only has a number.
     * @param senderBrand the listed business the sender is.
     */
    fun find(body: String, sender: String, senderName: String?, senderBrand: Brand?): Shop {
        val text = TextNormalizer.normalize(body)
        val sendsForOthers = senderBrand?.id in SENDS_FOR_OTHERS
        if (senderBrand != null && !sendsForOthers) return of(senderBrand)

        val mentioned = mentions(text)
        mentioned.firstOrNull { it.brand?.id !in SENDS_FOR_OTHERS }?.let { return it }
        if (senderBrand != null) {
            unlisted(text)?.let { return it }
            return mentioned.firstOrNull { it.brand?.id != senderBrand.id && it.brand?.id in WALLETS } ?: of(senderBrand)
        }
        if (senderName != null) return Shop("name:" + TextNormalizer.normalize(senderName), senderName)
        signature(body)?.let { return Shop("name:" + TextNormalizer.normalize(it), it) }
        site(text)?.let { return Shop("site:$it", it) }
        return Shop("sender:" + BrandSender.canonical(sender), sender)
    }

    private fun of(brand: Brand) = Shop("brand:" + brand.id, brand.name, brand)

    /** Listed businesses the text names as the place to buy from: "تخفیف X", "از X", "در X". Best first. */
    private fun mentions(text: String): List<Shop> {
        if (names.isEmpty()) return emptyList()
        val taken = ArrayList<IntRange>()
        val found = ArrayList<Triple<Int, Int, Shop>>()
        for (name in names) {
            for (m in name.pattern.findAll(text)) {
                if (taken.any { m.range.first <= it.last && it.first <= m.range.last }) continue
                taken.add(m.range)
                val before = text.substring(maxOf(0, m.range.first - 24), m.range.first)
                val rank = when {
                    OFFER_OF.containsMatchIn(before) -> 0
                    BOUGHT_AT.containsMatchIn(before) -> 1
                    else -> continue
                }
                // "تپسی شاپ", with only "تپسی" listed, is another shop.
                val more = OTHER_SHOP.find(text.substring(m.range.last + 1))?.takeIf { it.range.first == 0 }
                val shop = if (more == null) of(show(name.brand)) else (m.value + more.value).trim().let { Shop("name:$it", it) }
                found.add(Triple(rank, m.range.first, shop))
            }
        }
        if (found.isEmpty()) {
            // A Latin name stands out wherever it is: "حراج بزرگSample".
            latin.firstNotNullOfOrNull { n -> n.pattern.find(text)?.let { of(show(n.brand)) } }?.let { return listOf(it) }
        }
        return found.sortedWith(compareBy({ it.first }, { it.second })).map { it.third }
    }

    /** "از X خرید کن" for a shop that isn't listed. */
    private fun unlisted(text: String): Shop? {
        val name = BUY_FROM.findAll(text).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }
            .firstOrNull { it.length >= MIN_UNLISTED && it !in NOT_SHOPS && names.none { n -> n.pattern.containsMatchIn(it) } } ?: return null
        return Shop("name:$name", name)
    }

    /** The first line, when it reads like a name: a restaurant on a shared number starts with its own. */
    private fun signature(body: String): String? {
        val line = body.lineSequence().map { it.trim() }.firstOrNull { l -> l.any(Char::isLetter) } ?: return null
        if (line.any { it in "!?؟:،.%" || it.isDigit() }) return null
        val name = line.trim { !it.isLetter() && it != '‌' }.replace(SPACES, " ")
        if (name.length !in MIN_NAME..MAX_SIGNATURE) return null
        val words = TextNormalizer.normalize(name).split(SPACES)
        if (words.size > 3 || words.any { it in NOT_NAMES } || name.any { !it.isLetter() && it != ' ' && it != '‌' && it != '&' }) return null
        return name
    }

    /** A site given without a path; one with a path is mostly a link shortener. */
    private fun site(text: String): String? = SITE.find(text)?.groupValues?.get(1)

    private companion object {
        /** Wallets and instalment services: their codes work in other shops. */
        val WALLETS = setOf("snapp-pay", "digipay", "ewano", "azki-vam")

        /** ...and phone companies, whose apps hand out codes of others. */
        val SENDS_FOR_OTHERS = WALLETS + setOf("hamrahe-man", "mci", "irancell", "irancell-marketplace", "mobinnet", "tci", "kavenegar", "zarinpal", "zibal", "pec", "yektanet", "najva")

        /** Listed names that are also plain words: "jacket", "yes", "wall". */
        val EVERYDAY_WORDS = setOf("bale", "plan", "shecan", "divar", "jump", "the-one", "najva", "gerad", "zhaket", "google", "hamta")

        const val MIN_NAME = 3
        const val MIN_UNLISTED = 4
        const val MIN_LATIN = 5
        const val MAX_SIGNATURE = 28
        const val EDGE_BEFORE = "(?<![\\p{L}\\p{N}])"
        const val EDGE_AFTER = "(?![\\p{L}\\p{N}])"
        val SPACES = Regex("[\\s\\u200C]+")

        val OFFER_OF = Regex("$EDGE_BEFORE(?:تخفیف|هدیه|اعتبار|کد)(?: خرید| ویژه| سفارش)?(?: از)?(?: سوپرمارکت| فروشگاه| اپلیکیشن)?\\s*$|سوپرمارکت\\s*$")
        val BOUGHT_AT = Regex("$EDGE_BEFORE(?:از|در|فروشگاه|سایت|اپلیکیشن|مشتریان|فروشگاه ?های)\\s*$")
        val OTHER_SHOP = Regex("^ ?(?:شاپ|فود|مارکت|سرویس|باکس|تریپ|پلاس|کلاب)$EDGE_AFTER")
        val BUY_FROM = Regex("${EDGE_BEFORE}از (\\p{L}+) خرید$EDGE_AFTER|${EDGE_BEFORE}خرید از (\\p{L}+)$EDGE_AFTER")
        val NOT_SHOPS = setOf("فروشگاه", "سایت", "اپلیکیشن", "اینجا", "همینجا", "طریق", "لینک", "اعتبار", "درگاه", "همراه", "تمام", "همه", "کیف", "برنامه", "فروشگاههای")
        val NOT_NAMES = setOf(
            "تخفیف", "هدیه", "کد", "ویژه", "حراج", "جشنواره", "فروش", "سلام", "عزیز", "گرامی", "امروز", "امشب", "فردا", "فقط", "فرصت", "اخرین", "اخر",
            "مشتری", "مشترک", "کاربر", "دوست", "همراه", "روز", "شب", "هفته", "جدید", "رایگان", "ارسال", "خرید", "سفارش", "اعتبار", "تمدید", "شروع", "خبر",
            "ما", "شما", "این", "با", "تا", "برای", "رو", "را", "هم", "چی", "همه", "لغو", "هی", "بهترین", "پیشنهاد", "سورپرایز",
            "sale", "off", "code", "hi", "hello", "dear", "free", "new", "your", "gift", "offer", "today", "special",
        )
        val SITE = Regex("(?:https?://)?(?:www\\.)?(?<![a-z0-9@./-])([a-z0-9-]{4,}\\.(?:com|ir|site|shop|net|org|co|app|store))(?=/?(?:[^a-z0-9/.-]|$))")
    }
}
