package com.essage.core.intelligence

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/** What a movement was for. Built-in ones are named by the app; the user's own carry their [name]. */
data class MoneyCategory(
    /** Stored with labels and in backups: never change one. */
    val id: String,
    val side: Side,
    /** Whether money out under it is spending, and money in under it income. */
    val counts: Boolean = true,
    val name: String? = null,
) {
    enum class Side { Out, In, Both }

    fun fits(incoming: Boolean): Boolean = side == Side.Both || (side == Side.In) == incoming

    companion object {
        const val PEOPLE = "people"
        const val OWN = "own"
        const val BILLS = "bills"
        const val FEES = "fees"
        const val SALES = "sales"
        const val INTEREST = "interest"

        /** In the order the app offers them. */
        val BUILT_IN: List<MoneyCategory> = listOf(
            MoneyCategory("groceries", Side.Out),
            MoneyCategory("eating_out", Side.Out),
            MoneyCategory("shopping", Side.Out),
            MoneyCategory("transport", Side.Out),
            MoneyCategory("home", Side.Out),
            MoneyCategory(BILLS, Side.Out),
            MoneyCategory("health", Side.Out),
            MoneyCategory("fun", Side.Out),
            MoneyCategory(PEOPLE, Side.Out, counts = false),
            MoneyCategory(FEES, Side.Out),
            MoneyCategory("salary", Side.In),
            MoneyCategory(SALES, Side.In),
            MoneyCategory("paid_back", Side.In, counts = false),
            MoneyCategory(INTEREST, Side.In),
            MoneyCategory("other_in", Side.In, counts = false),
            MoneyCategory(OWN, Side.Both, counts = false),
        )
    }
}

/**
 * Names one movement by what its text says and when it came, never by the message's id: ids change
 * when messages are restored from a backup.
 */
data class MovementKey(val account: String, val incoming: Boolean, val rials: Long, val balance: Long?, val atMillis: Long) {
    override fun toString(): String = listOf(account, if (incoming) "+" else "-", rials, balance ?: "", atMillis).joinToString("|")

    companion object {
        fun of(movement: BankMovement, atMillis: Long) =
            MovementKey(accountOf(movement), movement.incoming, movement.rials, movement.balance, atMillis)

        /** "Saman|111-222": a bank that never says which account has one account with an empty number. */
        fun accountOf(movement: BankMovement): String = movement.bank.name + "|" + movement.account

        fun parse(key: String): MovementKey? {
            val parts = key.split('|')
            if (parts.size != 6 || parts[2] !in setOf("+", "-")) return null
            return MovementKey(
                account = parts[0] + "|" + parts[1],
                incoming = parts[2] == "+",
                rials = parts[3].toLongOrNull() ?: return null,
                balance = parts[4].toLongOrNull(),
                atMillis = parts[5].toLongOrNull() ?: return null,
            )
        }
    }
}

/** What is kept about one movement: the user's label and note, and the shop or card its code named. */
data class MoneyMark(
    val key: String,
    val category: String? = null,
    val payee: String? = null,
    /** Last four digits of the card the money went to. */
    val card: String? = null,
    val note: String? = null,
    val updatedAtMillis: Long = 0L,
)

/** Everything the user said about their money, and the texts can't. */
data class MoneyData(
    val marks: Map<String, MoneyMark> = emptyMap(),
    /** Accounts the user called business (true) or personal (false), by [MoneyAccount.key]. */
    val business: Map<String, Boolean> = emptyMap(),
    /** The user's own categories. */
    val custom: List<MoneyCategory> = emptyList(),
) {
    val categories: List<MoneyCategory> get() = MoneyCategory.BUILT_IN + custom
}

/** One movement, with what it was for as far as anyone knows. */
data class MoneyEntry(
    val key: String,
    val messageId: Long,
    val threadId: Long,
    val address: String,
    val atMillis: Long,
    val movement: BankMovement,
    val payee: String? = null,
    val card: String? = null,
    val category: MoneyCategory? = null,
    val by: By? = null,
    val note: String? = null,
) {
    /** Who chose the category: the user, an earlier label for the same shop or card, or the text itself. */
    enum class By { User, Remembered, Text }

    val account: String get() = MovementKey.accountOf(movement)
    val incoming: Boolean get() = movement.incoming
    val rials: Long get() = movement.rials
}

data class MoneyAccount(
    val key: String,
    val bank: Bank,
    /** As the bank writes it; empty when it doesn't say. */
    val number: String,
    val balance: Long?,
    val movements: Int,
    val business: Boolean,
    /** Money arrives early almost every morning, as card terminals settle: probably a business. */
    val settles: Boolean,
)

/** A month of the Persian calendar. */
data class MoneyMonth(val year: Int, val month: Int) : Comparable<MoneyMonth> {
    private val index: Int get() = year * 12 + month - 1

    operator fun plus(months: Int): MoneyMonth = (index + months).let { MoneyMonth(Math.floorDiv(it, 12), Math.floorMod(it, 12) + 1) }

    override fun compareTo(other: MoneyMonth): Int = index.compareTo(other.index)

    override fun toString(): String = "$year-$month"

    companion object {
        fun of(millis: Long, zone: ZoneId): MoneyMonth = of(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate())

        fun of(date: LocalDate): MoneyMonth = SolarHijri.of(date).let { MoneyMonth(it.year, it.month) }

        fun parse(text: String?): MoneyMonth? {
            val (year, month) = text?.split('-')?.mapNotNull(String::toIntOrNull)?.takeIf { it.size == 2 } ?: return null
            return MoneyMonth(year, month).takeIf { month in 1..12 }
        }
    }
}

/** Movements that belong together in a month: one category, or what has none yet. */
data class MoneyGroup(val id: String, val rials: Long, val count: Int) {
    companion object {
        /** Under the user's minimum, so it is never asked about. Spending. */
        const val SMALL = "#small"

        /** Card purchases without a label. Spending, whatever for. */
        const val PURCHASES = "#purchases"

        /** Withdrawals and transfers that could be anything: neither spending nor not, until labelled. */
        const val UNKNOWN = "#unknown"

        /** Deposits without a label: not income until the user says so. */
        const val DEPOSITS = "#deposits"
    }
}

data class MoneySummary(
    val month: MoneyMonth,
    val spent: Long,
    val income: Long,
    /** What makes up [spent], largest first. */
    val spending: List<MoneyGroup>,
    /** What makes up [income], largest first. */
    val earning: List<MoneyGroup>,
    /** Money that moved without being spent or earned, as far as is known. */
    val other: List<MoneyGroup>,
    /** Largest first. */
    val toLabel: List<MoneyEntry>,
    /** By account: how much a balance changed that no text explains. Negative when money is missing. */
    val unexplained: Map<String, Long>,
)

/** The bank texts on the phone as one book. Immutable; [MoneyBooks.build] makes it. */
class MoneyBook internal constructor(
    /** Newest first. */
    val entries: List<MoneyEntry>,
    val accounts: List<MoneyAccount>,
    private val gaps: List<Gap>,
    private val zone: ZoneId,
) {
    internal class Gap(val account: String, val month: MoneyMonth, val rials: Long)

    private val byMonth: Map<MoneyMonth, List<MoneyEntry>> = entries.groupBy { MoneyMonth.of(it.atMillis, zone) }
    private val businessAccounts: Set<String> = accounts.filter { it.business }.mapTo(HashSet()) { it.key }

    val firstMonth: MoneyMonth? get() = byMonth.keys.minOrNull()
    val hasBusiness: Boolean get() = businessAccounts.isNotEmpty()
    val hasPersonal: Boolean get() = accounts.any { !it.business }

    fun isBusiness(entry: MoneyEntry): Boolean = entry.account in businessAccounts

    fun entries(month: MoneyMonth, business: Boolean): List<MoneyEntry> = byMonth[month].orEmpty().filter { isBusiness(it) == business }

    /** One month of the personal or the [business] accounts. Below [minimumRials] nothing asks for a label. */
    fun summary(month: MoneyMonth, business: Boolean, minimumRials: Long): MoneySummary {
        val entries = entries(month, business)
        val groups = entries.groupBy { groupOf(it, minimumRials) }
            .map { (id, ones) -> MoneyGroup(id, ones.sumOf { it.rials }, ones.size) to ones.first() }
            .sortedByDescending { it.first.rials }
        val spending = groups.filter { (group, one) -> !one.incoming && counts(group.id, one) }.map { it.first }
        val earning = groups.filter { (group, one) -> one.incoming && counts(group.id, one) }.map { it.first }
        val counted = (spending + earning).mapTo(HashSet()) { it.id }
        return MoneySummary(
            month = month,
            spent = spending.sumOf { it.rials },
            income = earning.sumOf { it.rials },
            spending = spending,
            earning = earning,
            other = groups.map { it.first }.filter { it.id !in counted },
            toLabel = entries.filter { needsLabel(it, minimumRials) }.sortedByDescending { it.rials },
            unexplained = gaps.filter { it.month == month && (it.account in businessAccounts) == business }
                .groupBy { it.account }.mapValues { (_, ones) -> ones.sumOf { it.rials } }.filterValues { it != 0L },
        )
    }

    private fun counts(group: String, one: MoneyEntry): Boolean =
        one.category?.counts ?: (group == MoneyGroup.SMALL || group == MoneyGroup.PURCHASES)

    companion object {
        val EMPTY = MoneyBook(emptyList(), emptyList(), emptyList(), ZoneId.of("UTC"))

        fun needsLabel(entry: MoneyEntry, minimumRials: Long): Boolean = entry.category == null && entry.rials >= minimumRials

        /** Where [entry] is counted: its category's id, or one of [MoneyGroup]'s. */
        fun groupOf(entry: MoneyEntry, minimumRials: Long): String = when {
            entry.category != null -> entry.category.id
            entry.incoming -> MoneyGroup.DEPOSITS
            entry.movement.kind == BankMovement.Kind.Transfer && entry.rials < minimumRials -> MoneyGroup.UNKNOWN
            entry.rials < minimumRials -> MoneyGroup.SMALL
            entry.movement.kind == BankMovement.Kind.Purchase -> MoneyGroup.PURCHASES
            else -> MoneyGroup.UNKNOWN
        }
    }
}

/** Makes a [MoneyBook] of bank texts, and guesses labels. Pure. */
object MoneyBooks {
    /** One bank text and where it is on the phone. */
    data class Record(val messageId: Long, val threadId: Long, val address: String, val atMillis: Long, val text: BankText)

    fun build(records: List<Record>, data: MoneyData, zone: ZoneId): MoneyBook {
        val sorted = records.sortedWith(compareBy({ it.atMillis }, { it.messageId }))
        val moves = withoutRepeats(sorted.mapNotNull { r -> (r.text as? BankMovement)?.let { Move(r, it) } })
        val codes = linkCodes(moves, sorted)
        val own = ownMoves(moves)
        val settled = settlements(moves)
        val categories = data.categories.associateBy { it.id }
        val memory = Memory(data.marks.values.filter { it.category in categories })

        val entries = moves.map { move ->
            val mark = data.marks[move.key]
            val code = codes[move]
            val payee = code?.payee ?: mark?.payee
            val card = code?.card ?: mark?.card
            val m = move.movement
            fun fitting(id: String?) = id?.let(categories::get)?.takeIf { it.fits(m.incoming) }
            val said = fitting(mark?.category)
            val remembered = if (said == null && move !in own && !m.incoming) fitting(memory.of(payee, card)) else null
            val told = if (said == null && remembered == null) {
                fitting(
                    when {
                        move in own -> MoneyCategory.OWN
                        move in settled -> MoneyCategory.SALES
                        else -> automatic(m)
                    },
                )
            } else {
                null
            }
            MoneyEntry(
                key = move.key,
                messageId = move.record.messageId,
                threadId = move.record.threadId,
                address = move.record.address,
                atMillis = move.record.atMillis,
                movement = m,
                payee = payee,
                card = card,
                category = said ?: remembered ?: told,
                by = when {
                    said != null -> MoneyEntry.By.User
                    remembered != null -> MoneyEntry.By.Remembered
                    told != null -> MoneyEntry.By.Text
                    else -> null
                },
                note = mark?.note,
            )
        }

        val byAccount = moves.groupBy { it.account }
        val settling = settled.mapTo(HashSet()) { it.account }
        val accounts = byAccount.map { (key, ones) ->
            val last = ones.last().movement
            MoneyAccount(
                key = key,
                bank = last.bank,
                number = last.account,
                balance = ones.lastOrNull { it.movement.balance != null }?.movement?.balance,
                movements = ones.size,
                business = data.business[key] == true,
                settles = key in settling,
            )
        }.sortedWith(compareBy({ it.bank }, { -it.movements }))
        return MoneyBook(entries.asReversed(), accounts, byAccount.flatMap { (key, ones) -> gaps(key, ones, zone) }, zone)
    }

    /** What a text settles by itself; null leaves the question to the user. */
    fun automatic(movement: BankMovement): String? = when (movement.kind) {
        BankMovement.Kind.Bill -> MoneyCategory.BILLS.takeIf { !movement.incoming }
        BankMovement.Kind.Fee -> MoneyCategory.FEES.takeIf { !movement.incoming }
        BankMovement.Kind.Interest -> MoneyCategory.INTEREST.takeIf { movement.incoming }
        else -> null
    }

    /** The category the user last gave this shop, or this card, or null. */
    fun remembered(payee: String?, card: String?, data: MoneyData): MoneyCategory? {
        if (payee == null && card == null) return null
        val categories = data.categories.associateBy { it.id }
        return Memory(data.marks.values.filter { it.category in categories }).of(payee, card)?.let(categories::get)?.takeIf { it.fits(false) }
    }

    /**
     * The [limit] likeliest categories for a movement, best first: what the user chose for amounts
     * like it, at such an hour, from that account; then what its kind is usually for.
     */
    fun suggest(movement: BankMovement, atMillis: Long, data: MoneyData, limit: Int = 3): List<MoneyCategory> {
        val offered = offered(movement.incoming, data).associateBy { it.id }
        val scores = HashMap<String, Double>()
        for (mark in data.marks.values) {
            val category = mark.category?.takeIf { it in offered } ?: continue
            val past = MovementKey.parse(mark.key)?.takeIf { it.incoming == movement.incoming } ?: continue
            val amount = 1 - abs(ln(past.rials.coerceAtLeast(1).toDouble() / movement.rials.coerceAtLeast(1))) / AMOUNT_REACH
            if (amount <= 0) continue
            val apart = abs(minuteOfDay(past.atMillis) - minuteOfDay(atMillis)).let { minOf(it, DAY_MINUTES - it) }
            val hour = (1 - apart / HOUR_REACH).coerceAtLeast(0.0)
            val account = if (past.account == MovementKey.accountOf(movement)) 1.0 else 0.6
            val age = 0.5.pow(abs(atMillis - past.atMillis) / HALF_LIFE_MILLIS)
            scores.merge(category, amount * (0.4 + 0.6 * hour) * account * age, Double::plus)
        }
        val learned = scores.entries.sortedByDescending { it.value }.map { it.key }
        // The text says it is a transfer, which most often goes to someone.
        val first = if (!movement.incoming && movement.kind == BankMovement.Kind.Transfer) listOf(MoneyCategory.PEOPLE) else emptyList()
        return (first + learned + usual(movement)).distinct().mapNotNull(offered::get).take(limit)
    }

    /** Every category the user can give a movement, in order. */
    fun offered(incoming: Boolean, data: MoneyData): List<MoneyCategory> {
        val fitting = data.categories.filter { it.fits(incoming) }
        // The user's own come before "between my accounts", which closes the list.
        return fitting.filter { it.id != MoneyCategory.OWN } + fitting.filter { it.id == MoneyCategory.OWN }
    }

    private fun usual(movement: BankMovement): List<String> = when {
        movement.incoming -> listOf(MoneyCategory.SALES, "salary", "paid_back")
        movement.kind == BankMovement.Kind.Transfer -> listOf(MoneyCategory.PEOPLE, "home", MoneyCategory.OWN)
        else -> listOf("groceries", "eating_out", "shopping")
    }

    private class Move(val record: Record, val movement: BankMovement) {
        val account = MovementKey.accountOf(movement)
        val key = MovementKey.of(movement, record.atMillis).toString()
        val dated get() = BankLinks.Dated(movement, record.atMillis, record.messageId, record.address)
    }

    /** What the user chose for shops and cards; the latest choice counts. */
    private class Memory(marks: List<MoneyMark>) {
        private val shops = HashMap<String, String>()
        private val cards = HashMap<String, String>()

        init {
            for (mark in marks.sortedBy { it.updatedAtMillis }) {
                val category = mark.category ?: continue
                if (MovementKey.parse(mark.key)?.incoming != false) continue
                mark.payee?.let { shops[shopKey(it)] = category }
                mark.card?.let { cards[it] = category }
            }
        }

        fun of(payee: String?, card: String?): String? = payee?.let { shops[shopKey(it)] } ?: card?.let(cards::get)

        private fun shopKey(name: String) = TextNormalizer.normalize(name).trim().replace(SPACES, " ")
    }

    /** Some banks send a text twice: the same amount leaving the same balance as the one just before it. */
    private fun withoutRepeats(moves: List<Move>): List<Move> {
        val last = HashMap<String, Move>()
        return moves.filter { move ->
            val before = last.put(move.account, move)
            before == null || move.movement.balance == null || before.movement != move.movement ||
                move.record.atMillis - before.record.atMillis > REPEAT_MILLIS
        }
    }

    /** The code behind each payment; one code approves one payment. */
    private fun linkCodes(moves: List<Move>, records: List<Record>): Map<Move, BankCode> {
        val codes = records.mapNotNull { r -> (r.text as? BankCode)?.let { BankLinks.Dated(it, r.atMillis, r.messageId, r.address) } }
            .groupByTo(HashMap()) { it.value.bank to it.value.rials }
        val linked = HashMap<Move, BankCode>()
        for (move in moves) {
            val candidates = codes[move.movement.bank to move.movement.rials] ?: continue
            val code = BankLinks.codeFor(move.dated, candidates) ?: continue
            candidates.remove(code)
            linked[move] = code.value
        }
        return linked
    }

    /** Both halves of every move between the user's own accounts; each half has one other. */
    private fun ownMoves(moves: List<Move>): Set<Move> {
        val own = HashSet<Move>()
        for (same in moves.groupBy { it.movement.rials }.values) {
            if (same.size < 2) continue
            val free = same.associateByTo(LinkedHashMap()) { it.record.messageId }
            for (move in same) {
                if (move.record.messageId !in free) continue
                val other = BankLinks.otherSide(move.dated, free.values.map { it.dated }) ?: continue
                own += move
                own += free.getValue(other.messageId)
                free -= move.record.messageId
                free -= other.messageId
            }
        }
        return own
    }

    /**
     * Deposits that look like a card terminal's daily settlement: early in the morning in Iran, on an
     * account where that happened on at least [SETTLEMENT_DAYS] days in the month around it.
     */
    private fun settlements(moves: List<Move>): Set<Move> = moves
        .filter { it.movement.incoming && it.movement.kind == BankMovement.Kind.Other && minuteOfDay(it.record.atMillis) in SETTLEMENT_MINUTES }
        .groupBy { it.account }.values
        .flatMapTo(HashSet()) { ones ->
            ones.filter { one ->
                ones.filter { abs(it.record.atMillis - one.record.atMillis) <= SETTLEMENT_REACH_MILLIS }
                    .distinctBy { Math.floorDiv(it.record.atMillis + IRAN_OFFSET_MILLIS, DAY_MILLIS) }.size >= SETTLEMENT_DAYS
            }
        }

    /** Where a balance isn't what the text before it and this one's amount make it. */
    private fun gaps(account: String, moves: List<Move>, zone: ZoneId): List<MoneyBook.Gap> = moves.zipWithNext().mapNotNull { (a, b) ->
        val was = a.movement.balance ?: return@mapNotNull null
        val before = b.movement.balanceBefore ?: return@mapNotNull null
        if (before == was) null else MoneyBook.Gap(account, MoneyMonth.of(b.record.atMillis, zone), before - was)
    }

    private fun minuteOfDay(millis: Long): Int = (Math.floorMod(millis + IRAN_OFFSET_MILLIS, DAY_MILLIS) / 60_000L).toInt()

    private val SPACES = Regex("\\s+")
    private const val REPEAT_MILLIS = 60 * 60_000L

    /** Iran has had no summer time since 2022. */
    private const val IRAN_OFFSET_MILLIS = 12_600_000L
    private const val DAY_MILLIS = 86_400_000L
    private const val DAY_MINUTES = 24 * 60

    /** 3:30 to 5:30. */
    private val SETTLEMENT_MINUTES = 210..330
    private const val SETTLEMENT_DAYS = 5
    private const val SETTLEMENT_REACH_MILLIS = 30 * DAY_MILLIS

    /** An amount five times larger or smaller says nothing. */
    private val AMOUNT_REACH = ln(5.0)
    private const val HOUR_REACH = 240.0
    private const val HALF_LIFE_MILLIS = 60.0 * DAY_MILLIS
}
