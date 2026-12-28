package com.essage.app.money

import android.content.SharedPreferences
import androidx.core.content.edit
import com.essage.app.bank.BankFace
import com.essage.app.settings.AppSettings
import com.essage.core.data.MoneyStore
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
import com.essage.core.intelligence.MovementKey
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
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The book as last read, what the user said about it, and how its banks are shown. */
class MoneyState(val book: MoneyBook, val data: MoneyData, val faces: Map<Bank, BankFace> = emptyMap()) {
    companion object {
        val EMPTY = MoneyState(MoneyBook.EMPTY, MoneyData())
    }
}

/** What a card about money asks: which category [key]'s movement belongs to. */
data class MoneyAsk(
    val key: String,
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
) {
    val store: MoneyStore by lazy(store)

    /** What was read from one text; kept so only new texts are read again. */
    private class Read(val dateMillis: Long, val text: BankText?)

    private val lock = Mutex()
    private var read: Map<Long, Read> = emptyMap()

    val enabled: Boolean get() = settings.value.money

    private val on: Flow<Boolean> = settings.map { it.money }.distinctUntilChanged()

    /** The last state, so a screen has something to draw at once. */
    @Volatile var latest: MoneyState? = null
        private set

    /** Follows the texts and the labels while collected; empty while Money is off. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val state: Flow<MoneyState> = on.flatMapLatest { on ->
        if (!on || !canRead()) {
            flowOf(MoneyState.EMPTY)
        } else {
            combine(repository.conversations(), this.store.changes()) { conversations, data -> conversations to data }
                .conflate()
                .map { (conversations, data) -> load(conversations, data) }
        }
    }.flowOn(Dispatchers.IO)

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

    private suspend fun load(conversations: List<Conversation>, data: MoneyData): MoneyState = lock.withLock {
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
        val book = MoneyBooks.build(records, data, zone())
        val seen = book.entries.isNotEmpty()
        if (prefs.getBoolean(SEEN, false) != seen) prefs.edit { putBoolean(SEEN, seen) }
        // The conversation written last names the bank.
        val faces = HashMap<Bank, BankFace>()
        for (one in banks) bankOf(one)?.let { bank -> faces.getOrPut(bank) { face(bank, one.recipients.single()) } }
        MoneyState(book, data, faces).also { latest = it }
    }

    /**
     * What the card for [movement] asks, or null: Money is off, or the amount is under the user's
     * minimum. Looks at earlier labels only, never through old texts, so no popup waits for it.
     */
    fun ask(movement: BankMovement, atMillis: Long, payee: String?, card: String?): MoneyAsk? {
        val settings = settings.value
        if (!settings.money || movement.rials < settings.moneyMinimum.rials) return null
        val data = store.current()
        val key = MovementKey.of(movement, atMillis).toString()
        val chosen = data.marks[key]?.category
            ?: MoneyBooks.remembered(payee, card, data)?.id?.takeIf { !movement.incoming }
            ?: MoneyBooks.automatic(movement)
        return MoneyAsk(
            key = key,
            suggested = MoneyBooks.suggest(movement, atMillis, data),
            all = MoneyBooks.offered(movement.incoming, data),
            chosen = data.categories.firstOrNull { it.id == chosen },
        )
    }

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
