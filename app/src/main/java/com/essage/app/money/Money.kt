package com.essage.app.money

import android.content.SharedPreferences
import androidx.core.content.edit
import com.essage.app.bank.BankFace
import com.essage.app.settings.AppSettings
import com.essage.core.data.MoneyStore
import com.essage.core.data.ParticipantKey
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankCode
import com.essage.core.intelligence.BankLinks
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.BankText
import com.essage.core.intelligence.BankTexts
import com.essage.core.intelligence.MoneyBook
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyMonth
import com.essage.core.intelligence.MoneyOptions
import com.essage.core.intelligence.MoneyRule
import com.essage.core.intelligence.MovementKey
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The book as last read, what the user said about it, and how its banks are shown. */
class MoneyState(
    val book: MoneyBook,
    val data: MoneyData,
    val faces: Map<Bank, BankFace> = emptyMap(),
    /** Who shops and cards can belong to, last written first. */
    val contacts: List<MoneyContact> = emptyList(),
) {
    fun contact(key: String?): MoneyContact? = key?.let { contacts.firstOrNull { c -> c.key == it } }

    companion object {
        val EMPTY = MoneyState(MoneyBook.EMPTY, MoneyData())
    }
}

/** One conversation with one person or business: [key] is its [ParticipantKey]. */
data class MoneyContact(val key: String, val title: String, val threadId: Long, val brand: Brand? = null)

/** What a card about money asks: which category the movements of [keys] belong to. */
data class MoneyAsk(
    /** Empty on the sample card in Settings. */
    val keys: List<String>,
    /** The likeliest, best first. */
    val suggested: List<MoneyCategory>,
    val all: List<MoneyCategory>,
    /** Filled in already, from an earlier label for this shop or card or from the text itself. */
    val chosen: MoneyCategory? = null,
)

/**
 * The bank texts as a money book (Settings > Money). Movements are never stored: they are read from
 * the texts each time, so a deleted text takes its movement along. Only labels, notes and what the
 * user said about accounts are kept ([MoneyStore]).
 *
 * With [AppSettings.money] off nothing here reads, asks or keeps anything.
 */
class Money(
    private val repository: MessagesRepository,
    store: () -> MoneyStore,
    private val settings: StateFlow<AppSettings>,
    private val face: (Bank, Recipient) -> BankFace,
    private val prefs: SharedPreferences,
    private val canRead: () -> Boolean,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Every name a listed business goes by. */
    private val brandNames: (Brand) -> List<String> = { listOf(it.name) },
) {
    val store: MoneyStore by lazy(store)

    /** What was read from one text; kept so only new texts are read again. */
    private class Read(val dateMillis: Long, val text: BankText?)

    private val lock = Mutex()
    private var read: Map<Long, Read> = emptyMap()

    val enabled: Boolean get() = settings.value.money

    private val on: Flow<Boolean> = settings.map { it.money }.distinctUntilChanged()

    private val options: Flow<MoneyOptions> = settings.map { it.moneyOptions }.distinctUntilChanged()

    /** Whether there was anything to open the last time; what the inbox starts from. */
    val wasAvailable: Boolean get() = enabled && prefs.getBoolean(SEEN, false)

    /** The last state, so a screen has something to draw at once. */
    @Volatile var latest: MoneyState? = null
        private set

    /** Follows the texts and the labels while collected; empty while Money is off. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<MoneyState> = on.flatMapLatest { on ->
        if (!on || !canRead()) {
            flowOf(MoneyState.EMPTY)
        } else {
            combine(repository.conversations(), this.store.changes(), options, ::Triple)
                .conflate()
                .map { (conversations, data, options) -> load(conversations, data, options) }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * How many movements of this month have no label, for the inbox's bar. Unlike [state] it reads
     * again only as bank texts come and go, not with every text.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val toLabel: Flow<Int> = on.flatMapLatest { on ->
        if (!on || !canRead()) {
            flowOf(0)
        } else {
            val conversations = repository.conversations()
                .distinctUntilChanged { a, b -> bankTexts(a) == bankTexts(b) }
            combine(conversations, this.store.changes(), options, ::Triple)
                .conflate()
                .map { (all, data, options) ->
                    val book = load(all, data, options).book
                    val month = book.monthOf(System.currentTimeMillis())
                    book.summary(month, business = false).toLabel.size + book.summary(month, business = true).toLabel.size
                }
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    private fun bankTexts(all: List<Conversation>) = all.filter { bankOf(it) != null }.map { it.threadId to it.dateMillis }

    /**
     * Whether there is anything to open: Money is on and a bank Essage can read has texted. Cheap:
     * looks only at who the [conversations] are with.
     */
    fun available(conversations: Flow<List<Conversation>>): Flow<Boolean> =
        combine(on, conversations) { on, all ->
            // Remembered: a bank's thread can leave the inbox while its last text is a code.
            on && (prefs.getBoolean(SEEN, false) || all.any { bankOf(it) != null })
        }.distinctUntilChanged()

    private fun bankOf(conversation: Conversation): Bank? = conversation.recipients.singleOrNull()?.let { Bank.of(it.address) }

    private suspend fun load(conversations: List<Conversation>, stored: MoneyData, options: MoneyOptions): MoneyState = lock.withLock {
        val banks = conversations.filter { bankOf(it) != null }
        val messages = repository.incomingSmsIn(banks.map { it.threadId })
        val fresh = HashMap<Long, Read>(messages.size * 2)
        val records = messages.mapNotNull { message ->
            val known = read[message.id]?.takeIf { it.dateMillis == message.dateMillis }
                ?: Read(message.dateMillis, BankTexts.read(message.address, message.body))
            fresh[message.id] = known
            known.text?.let { MoneyBooks.Record(message.id, message.threadId, message.address, message.dateMillis, it) }
        }
        read = fresh
        val contacts = conversations.filter { it.recipients.size == 1 && bankOf(it) == null }.map { one ->
            val person = one.recipients.single()
            MoneyContact(ParticipantKey.normalize(person.address), one.title, one.threadId, person.brand)
        }.distinctBy { it.key }
        // A shop in a code and the brand that texts are one, whichever way its name is written.
        val data = stored.withLinks(
            contacts.flatMap { contact ->
                (contact.brand?.let(brandNames) ?: listOf(contact.title)).map { MoneyRule(MoneyRule.Kind.Payee, MoneyRule.shopKey(it), contact = contact.key) }
            },
        )
        val book = MoneyBooks.build(records, data, zone(), options)
        val seen = book.entries.isNotEmpty()
        if (prefs.getBoolean(SEEN, false) != seen) prefs.edit { putBoolean(SEEN, seen) }
        // The conversation written last names the bank.
        val faces = HashMap<Bank, BankFace>()
        for (one in banks) bankOf(one)?.let { bank -> faces.getOrPut(bank) { face(bank, one.recipients.single()) } }
        MoneyState(book, data, faces, contacts).also { latest = it }
    }

    /**
     * What the card for [movement] asks, or null: Money is off, or the amount is under the user's
     * minimum, or the user left the account out. Looks at earlier labels and rules only, never
     * through old texts, so no popup waits for it.
     */
    fun ask(movement: BankMovement, atMillis: Long, payee: String?, card: String?): MoneyAsk? {
        val settings = settings.value
        val minimum = if (movement.incoming) settings.moneyDepositMinimum else settings.moneyMinimum
        if (!settings.money || movement.rials < minimum.rials) return null
        val data = store.current()
        if (MovementKey.accountOf(movement) in data.leftOut) return null
        val key = MovementKey.of(movement, atMillis).toString()
        return MoneyAsk(
            keys = listOf(key),
            suggested = MoneyBooks.suggest(movement, atMillis, data),
            all = MoneyBooks.offered(movement.incoming, data),
            chosen = data.marks[key]?.category?.let { id -> data.categories.firstOrNull { it.id == id } }
                ?: MoneyBooks.filledIn(movement, payee, card, data),
        )
    }

    /** What the card for a night's deposits to one account asks; [keys] are theirs. Reads the book: they may be routine sales. */
    suspend fun askDeposits(keys: List<String>): MoneyAsk? {
        val settings = settings.value
        if (!settings.money || !settings.moneyAskOnCard) return null
        val state = state.first()
        val entries = state.book.entries.filter { it.key in keys }
        val largest = entries.maxByOrNull { it.rials } ?: return null
        if (entries.sumOf { it.rials } < settings.moneyDepositMinimum.rials || largest.account in state.data.leftOut) return null
        return MoneyAsk(
            keys = entries.map { it.key },
            suggested = MoneyBooks.suggest(largest.movement, largest.atMillis, state.data),
            all = MoneyBooks.offered(incoming = true, state.data),
            chosen = entries.map { it.category }.distinct().singleOrNull(),
        )
    }

    /** What went to (or came in under) [category] in the month of the movement [key], and that month. */
    suspend fun monthOf(key: String, category: String): Pair<MoneyMonth, Long>? {
        if (!enabled) return null
        val book = state.first().book
        val entry = book.entries.firstOrNull { it.key == key } ?: return null
        val month = book.monthOf(entry)
        return month to book.shares(month, book.isBusiness(entry), category).sumOf { it.rials }
    }

    /** The user's name for a shop or a card. */
    fun nameOf(payee: String?, card: String?): String? = if (enabled) store.current().link(payee, card)?.title else null

    /**
     * Keeps the shop or card behind a payment that just arrived: only its code names them, and codes
     * are often deleted soon after.
     */
    suspend fun arrived(sms: IncomingSms) {
        if (!enabled || sms.isMms || sms.isFlash) return
        val movement = BankTexts.read(sms.address, sms.body) as? BankMovement ?: return
        if (movement.incoming) return
        val codes = repository.incomingSmsBefore(Long.MAX_VALUE, MAX_RECENT, sms.dateMillis - BankLinks.CODE_WINDOW_MILLIS, -1L)
            .mapNotNull(::codeIn)
        val code = BankLinks.codeFor(BankLinks.Dated(movement, sms.dateMillis, sms.messageId, sms.address), codes)?.value ?: return
        store.remember(MovementKey.of(movement, sms.dateMillis).toString(), code.payee, code.card)
    }

    /**
     * Keeps who [movements] went to with them, as [arrived] does for new ones: a label then also
     * fills in the next payment to the same shop or card.
     */
    suspend fun keepPayees(movements: Collection<String>) {
        val state = latest ?: return
        val marks = store.current().marks
        for (entry in state.book.entries) {
            if (entry.key !in movements || entry.incoming || (entry.payee == null && entry.card == null)) continue
            val mark = marks[entry.key]
            if (mark?.payee == null && mark?.card == null && mark?.name == null) store.remember(entry.key, entry.payee, entry.card)
        }
    }

    private fun codeIn(message: Message): BankLinks.Dated<BankCode>? =
        (BankTexts.read(message.address, message.body) as? BankCode)?.let { BankLinks.Dated(it, message.dateMillis, message.id, message.address) }

    companion object {
        const val PREFS = "money"
        private const val SEEN = "seen"
        private const val MAX_RECENT = 100
    }
}

/** How [entry]'s bank is shown. */
internal fun MoneyState.face(entry: MoneyEntry): BankFace? = faces[entry.movement.bank]
