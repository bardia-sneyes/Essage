package com.essage.app.discounts

import android.content.SharedPreferences
import androidx.core.content.edit
import com.essage.app.brands.ListedBrand
import com.essage.core.data.StarredMessages
import com.essage.core.intelligence.Discount
import com.essage.core.intelligence.DiscountCodes
import com.essage.core.intelligence.Intelligence
import com.essage.core.intelligence.MessageCategory
import com.essage.core.intelligence.MessageInput
import com.essage.core.intelligence.withoutSpamLists
import com.essage.core.otp.OtpDetector
import com.essage.core.otp.SenderOtpRule
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessagesRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One code that may still work, and the text it came in. */
data class DiscountOffer(
    val discount: Discount,
    val shop: Shop,
    /** Who sent it, when that isn't the shop itself and has a name. */
    val sentBy: String?,
    val sentMillis: Long,
    val threadId: Long,
    val address: String,
    /** The text it came in, as [StarredMessages.keyOf] writes it. */
    val messageKey: String,
    /** How the conversation is titled. */
    val sender: String,
    val senderBrand: Brand?,
) {
    /** The same code for the same shop is one offer, however often it is sent. */
    val key: String = discount.code.uppercase(Locale.ROOT) + "|" + shop.key
}

/** The codes of one shop, soonest end first. */
data class ShopDiscounts(val shop: Shop, val offers: List<DiscountOffer>)

/** How many codes there are, over all shops. */
fun List<ShopDiscounts>.codes(): Int = sumOf { it.offers.size }

/** How the app names senders and businesses; one place to swap in a test. */
interface ShopNames {
    /** The listed businesses; empty with business names off. */
    fun listed(): List<ListedBrand>
    fun shown(brand: ListedBrand): Brand

    /** Goes up when a name may have changed. */
    val revision: Flow<Int>
}

/**
 * Discount codes out of the received texts, hidden ads included. Nothing about them is stored:
 * they are read again from the texts each time, so deleting a text takes its code along. Only
 * "used" is remembered, and how many codes there were.
 */
class Discounts(
    private val repository: MessagesRepository,
    private val names: ShopNames,
    private val isBlocked: suspend (address: String) -> Boolean,
    /** What the person said about a sender's one-time codes. */
    private val codeRule: (address: String) -> SenderOtpRule?,
    private val prefs: SharedPreferences,
    private val canRead: () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    /** What was read from one text; kept so only new texts are read again. */
    private class Read(val dateMillis: Long, val rule: SenderOtpRule?, val found: List<Discount>)

    private val lock = Mutex()
    private var read: Map<Long, Read> = emptyMap()
    private val usedChanges = MutableStateFlow(0)

    /** The last list, so the screen has something to draw at once. */
    @Volatile var latest: List<ShopDiscounts>? = null
        private set

    /** The codes that may still work, by shop, soonest end first. Follows the texts while collected. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val shops: Flow<List<ShopDiscounts>> = flow {
        if (!canRead()) {
            emit(emptyList())
        } else {
            emitAll(combine(repository.conversations(), names.revision.distinctUntilChanged(), usedChanges) { _, _, _ -> }.conflate().map { load() })
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /**
     * How many codes there are, for a way in that is only there when it leads somewhere.
     * Starts with what was known last and looks again [settleMillis] after each of [changes], so it
     * never competes with whoever draws those.
     */
    fun count(changes: Flow<*>, settleMillis: Long = SETTLE_MILLIS): Flow<Int> = flow {
        emit(if (canRead()) latest?.codes() ?: prefs.getInt(COUNT, 0) else 0)
        emitAll(
            changes.conflate().map {
                delay(settleMillis)
                if (canRead()) load().codes() else 0
            },
        )
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /**
     * Takes [offer] off the list. The same code sent again stays off too, unless it then works
     * for longer than it did.
     */
    fun markUsed(offer: DiscountOffer) {
        prefs.edit { putLong(offer.key, offer.lastDay().toEpochDay()) }
        usedChanges.update { it + 1 }
    }

    fun undoUsed(offer: DiscountOffer) {
        prefs.edit { remove(offer.key) }
        usedChanges.update { it + 1 }
    }

    internal suspend fun load(): List<ShopDiscounts> = lock.withLock {
        val nowMillis = now()
        val today = dayOf(nowMillis)
        val texts = texts(nowMillis - SCAN_MILLIS)
        val fresh = HashMap<Long, Read>(texts.size * 2)
        val withCodes = texts.mapNotNull { text ->
            val rule = codeRule(text.address)
            val known = read[text.id]?.takeIf { it.dateMillis == text.dateMillis && it.rule == rule } ?: Read(text.dateMillis, rule, read(text, rule))
            fresh[text.id] = known
            if (known.found.isEmpty()) null else text to known.found
        }
        read = fresh

        val finder = ShopFinder(names.listed(), names::shown)
        val blocked = HashMap<String, Boolean>()
        val offers = LinkedHashMap<String, DiscountOffer>()
        // Newest first: what the last text says about a code counts.
        for ((text, found) in withCodes.asReversed()) {
            if (blocked.getOrPut(text.address) { isBlocked(text.address) }) continue
            val sender = repository.recipient(text.address)
            val shop = finder.find(text.body, text.address, sender.displayName ?: sender.brand?.name, sender.brand)
            for (discount in found) {
                val offer = DiscountOffer(
                    discount = discount,
                    shop = shop,
                    sentBy = (sender.displayName ?: sender.brand?.name).takeIf { it != shop.name },
                    sentMillis = text.dateMillis,
                    threadId = text.threadId,
                    address = text.address,
                    messageKey = StarredMessages.keyOf(text.id, text.isMms),
                    sender = sender.label,
                    senderBrand = sender.brand,
                )
                val newer = offers[offer.key]
                if (newer == null) {
                    offers[offer.key] = offer
                } else if (newer.discount.ends == null && discount.ends != null && discount.ends!! >= dayOf(newer.sentMillis)) {
                    // A reminder often leaves the end out.
                    offers[offer.key] = newer.copy(discount = newer.discount.copy(ends = discount.ends))
                }
            }
        }

        val used = used(today)
        val working = offers.values.filter { offer ->
            val ends = offer.discount.ends
            val on = if (ends != null) ends >= today else dayOf(offer.sentMillis).plusDays(UNDATED_DAYS) >= today
            on && (used[offer.key]?.let { offer.lastDay().toEpochDay() > it } ?: true)
        }
        val soonest = compareBy<DiscountOffer>({ it.discount.ends ?: LocalDate.MAX }, { -it.sentMillis })
        working.groupBy { it.shop.key }.values
            .map { ShopDiscounts(it.first().shop, it.sortedWith(soonest)) }
            .sortedWith { a, b -> soonest.compare(a.offers.first(), b.offers.first()) }
            .also {
                latest = it
                if (prefs.getInt(COUNT, 0) != it.codes()) prefs.edit { putInt(COUNT, it.codes()) }
            }
    }

    /** Received texts since [sinceMillis], oldest first. */
    private suspend fun texts(sinceMillis: Long): List<Message> {
        val all = ArrayList<Message>()
        var afterMillis = sinceMillis
        var afterId = -1L
        while (true) {
            val page = repository.incomingSmsBefore(Long.MAX_VALUE, PAGE, afterMillis, afterId)
            page.filterTo(all) { DiscountCodes.mayHaveCode(it.body) }
            if (page.size < PAGE) return all
            afterMillis = page.last().dateMillis
            afterId = page.last().id
        }
    }

    private fun read(text: Message, rule: SenderOtpRule?): List<Discount> {
        val found = DiscountCodes.read(text.body, Instant.ofEpochMilli(text.dateMillis).atZone(zone()).toLocalDateTime())
        if (found.isEmpty()) return found
        // A code of only digits may be one to sign in with. With letters and an offer around it, it's a discount.
        if (found.all { d -> d.code.all(Char::isDigit) }) {
            val login = OtpDetector.detect(text.body, text.address, rule)
            if (login != null && login.confidence >= OtpDetector.POPUP_THRESHOLD) return emptyList()
        }
        // Hidden ads are welcome here; what looks like a scam isn't.
        val input = MessageInput(text.body, text.address, timestampMillis = text.dateMillis)
        val scam = Intelligence.engine.categorizer.withoutSpamLists().categorize(input).category == MessageCategory.Spam
        return if (scam) emptyList() else found
    }

    /** The last day an offer is known to be good: its end, or the day it was sent. */
    private fun DiscountOffer.lastDay(): LocalDate = discount.ends ?: dayOf(sentMillis)

    /** Used codes with the last day they counted for. Those long over are forgotten. */
    private fun used(today: LocalDate): Map<String, Long> {
        val all = prefs.all.mapNotNull { (key, value) -> (value as? Long)?.let { key to it } }.toMap()
        val over = all.filterValues { it < today.toEpochDay() - FORGET_DAYS }.keys
        if (over.isNotEmpty()) prefs.edit { over.forEach(::remove) }
        return all - over
    }

    private fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()

    companion object {
        const val PREFS = "discounts"

        /** A code without an end is shown this long after it was sent. */
        const val UNDATED_DAYS = 30L
        private const val FORGET_DAYS = UNDATED_DAYS + 1

        /** Codes good for longer than half a year are rare. */
        private const val SCAN_MILLIS = 180L * 24 * 60 * 60 * 1000
        private const val PAGE = 500

        /** No clash with the used codes in the same file: those have a "|" in them. */
        private const val COUNT = "count"
        private const val SETTLE_MILLIS = 1_500L
    }
}
