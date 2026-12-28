package com.essage.core.intelligence

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap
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
    /** Which picture it has, when the user picked another. */
    val icon: String? = null,
    /** Not offered any more; what is filed under it stays there. */
    val hidden: Boolean = false,
    /** The most the user means to spend on it in a month. */
    val limitRials: Long? = null,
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
    /** The card the money went to, as [BankCard] writes it. */
    val card: String? = null,
    val note: String? = null,
    val updatedAtMillis: Long = 0L,
    /** What the user calls the shop or person, over what the code said. */
    val name: String? = null,
    /** Split over several categories; adds up to the whole amount. [category] is then the largest one. */
    val parts: List<MoneyPart> = emptyList(),
    /** Whose money this one was, when not the account's; null follows the account. */
    val business: Boolean? = null,
) {
    /** Whether anything is worth keeping. */
    val isEmpty: Boolean get() = category == null && payee == null && card == null && note == null && name == null && parts.isEmpty() && business == null
}

/** One share of a payment for several things. */
data class MoneyPart(val category: String, val rials: Long)

/** How the user changed a category, built in or their own: [id] is its category's. */
data class MoneyLook(
    val id: String,
    val name: String? = null,
    val icon: String? = null,
    val hidden: Boolean = false,
    /** Its place in the list; null keeps the usual one. */
    val position: Int? = null,
    val limitRials: Long? = null,
)

/** Something the user settled once for many payments. */
data class MoneyRule(
    val kind: Kind,
    /** A conversation's key ([Kind.Contact]), [payeeKey]'s ([Kind.Payee]) or [amountKey]'s ([Kind.Amount]). */
    val key: String,
    /** The label it gives; [ASK] for none, ever. Not for [Kind.Payee]. */
    val category: String? = null,
    /** Whose shop or card a [Kind.Payee] is: a conversation's key. */
    val contact: String? = null,
    /** What it is called: the user's name for a shop or card, or whose rule it is. */
    val title: String? = null,
) {
    enum class Kind { Contact, Payee, Amount }

    companion object {
        /** Every payment asks, whatever the last one was for. */
        const val ASK = "ask"

        fun shopKey(name: String): String = "shop:" + TextNormalizer.normalize(name).filterNot { it.isWhitespace() }

        fun cardKey(card: String): String = "card:$card"

        fun payeeKey(payee: String?, card: String?): String? = payee?.let(::shopKey) ?: card?.let(::cardKey)

        fun amountKey(account: String, incoming: Boolean, rials: Long): String = "$account|${if (incoming) "+" else "-"}|$rials"
    }
}

/** The user's choices about how things are counted and asked. */
data class MoneyOptions(
    /** Smaller payments never ask, and count as "Small amounts". */
    val minimumRials: Long = 0,
    val depositMinimumRials: Long = 0,
    /** The day of the Persian month a month starts on, 1 to 28: the day the salary comes, say. */
    val monthStart: Int = 1,
    /** Money sent to people is spending. */
    val countPeople: Boolean = false,
    /** Routine early deposits are filed as sales. */
    val autoSales: Boolean = true,
)

/** Everything the user said about their money, and the texts can't. */
data class MoneyData(
    val marks: Map<String, MoneyMark> = emptyMap(),
    /** Accounts the user called business (true) or personal (false), by [MoneyAccount.key]. */
    val business: Map<String, Boolean> = emptyMap(),
    /** The user's own categories. */
    val custom: List<MoneyCategory> = emptyList(),
    /** What the user calls their accounts. */
    val accountNames: Map<String, String> = emptyMap(),
    /** Accounts in no total. */
    val leftOut: Set<String> = emptySet(),
    val looks: Map<String, MoneyLook> = emptyMap(),
    val rules: List<MoneyRule> = emptyList(),
) {
    /** Every category as the user has it, in their order; also the hidden ones. */
    val categories: List<MoneyCategory> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        (MoneyCategory.BUILT_IN + custom).withIndex()
            .sortedWith(compareBy({ looks[it.value.id]?.position ?: it.index }, { it.index }))
            .map { (_, category) ->
                val look = looks[category.id] ?: return@map category
                category.copy(name = look.name ?: category.name, icon = look.icon, hidden = look.hidden, limitRials = look.limitRials)
            }
    }

    fun rule(kind: MoneyRule.Kind, key: String): MoneyRule? = rules.firstOrNull { it.kind == kind && it.key == key }

    /** The conversation whose shop or card this is, if the user or a brand's name said so. */
    fun contactOf(payee: String?, card: String?): String? = link(payee, card)?.contact

    /** What is kept about a shop or card: whose it is, and the user's name for it. */
    fun link(payee: String?, card: String?): MoneyRule? {
        payee?.let { links[MoneyRule.shopKey(it)] }?.let { return it }
        return card?.let { one -> cardLinks.firstOrNull { BankCard.same(it.key.removePrefix("card:"), one) } }
    }

    private val links by lazy(LazyThreadSafetyMode.PUBLICATION) { rules.filter { it.kind == MoneyRule.Kind.Payee }.associateBy { it.key } }
    private val cardLinks by lazy(LazyThreadSafetyMode.PUBLICATION) { links.values.filter { it.key.startsWith("card:") } }

    /** With links nobody had to make (a brand's name is its shop's); the user's own word goes first. */
    fun withLinks(links: List<MoneyRule>): MoneyData {
        val fresh = links.filter { it.key !in this.links }.distinctBy { it.key }
        return if (fresh.isEmpty()) this else copy(rules = rules + fresh)
    }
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
    /** What the user calls the shop or the card's owner. */
    val who: String? = null,
    val category: MoneyCategory? = null,
    val by: By? = null,
    val note: String? = null,
    /** Over several categories, adding up to [rials]; empty when it is for one thing. */
    val parts: List<Pair<MoneyCategory, Long>> = emptyList(),
    /** Whose money it was, when the user said so for this one. */
    val business: Boolean? = null,
) {
    /** Who chose the category: the user, a rule of theirs, an earlier label for the same shop or card, or the text itself. */
    enum class By { User, Rule, Remembered, Text }

    /** What it was for: one share, or several when split. */
    val shares: List<MoneyShare>
        get() = if (parts.isEmpty()) listOf(MoneyShare(this, category, rials)) else parts.map { (category, rials) -> MoneyShare(this, category, rials) }

    val account: String get() = MovementKey.accountOf(movement)
    val incoming: Boolean get() = movement.incoming
    val rials: Long get() = movement.rials
}

/** The part of [entry] that went to one [category]. */
data class MoneyShare(val entry: MoneyEntry, val category: MoneyCategory?, val rials: Long)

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
    /** What the user calls it. */
    val name: String? = null,
    /** Counted nowhere. */
    val leftOut: Boolean = false,
)

/** A month of the Persian calendar, from the day of it the user's months start on. */
data class MoneyMonth(val year: Int, val month: Int) : Comparable<MoneyMonth> {
    private val index: Int get() = year * 12 + month - 1

    operator fun plus(months: Int): MoneyMonth = (index + months).let { MoneyMonth(Math.floorDiv(it, 12), Math.floorMod(it, 12) + 1) }

    override fun compareTo(other: MoneyMonth): Int = index.compareTo(other.index)

    override fun toString(): String = "$year-$month"

    /** Its first day; [start] is at most 28, which every month has. */
    fun firstDay(start: Int = 1): LocalDate = checkNotNull(SolarHijri.toDate(year, month, start))

    fun length(start: Int = 1): Int = ChronoUnit.DAYS.between(firstDay(start), (this + 1).firstDay(start)).toInt()

    companion object {
        fun of(millis: Long, zone: ZoneId, start: Int = 1): MoneyMonth = of(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate(), start)

        fun of(date: LocalDate, start: Int = 1): MoneyMonth =
            SolarHijri.of(date).let { MoneyMonth(it.year, it.month) + if (it.day < start) -1 else 0 }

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
    val options: MoneyOptions = MoneyOptions(),
) {
    internal class Gap(val account: String, val month: MoneyMonth, val rials: Long)

    private val leftOut: Set<String> = accounts.filter { it.leftOut }.mapTo(HashSet()) { it.key }
    private val byMonth: Map<MoneyMonth, List<MoneyEntry>> = entries.filter { it.account !in leftOut }.groupBy(::monthOf)
    private val businessAccounts: Set<String> = accounts.filter { it.business }.mapTo(HashSet()) { it.key }
    private val summaries = ConcurrentHashMap<Pair<MoneyMonth, Boolean>, MoneySummary>()

    val firstMonth: MoneyMonth? = byMonth.keys.minOrNull()
    val hasBusiness: Boolean = businessAccounts.any { it !in leftOut } || entries.any { it.business == true }
    val hasPersonal: Boolean = accounts.any { !it.business && !it.leftOut } || entries.any { it.business == false }

    fun monthOf(millis: Long): MoneyMonth = MoneyMonth.of(millis, zone, options.monthStart)

    fun monthOf(entry: MoneyEntry): MoneyMonth = monthOf(entry.atMillis)

    /** Which day of its month, from 0. */
    fun dayOf(millis: Long): Int =
        ChronoUnit.DAYS.between(monthOf(millis).firstDay(options.monthStart), Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()).toInt()

    fun isBusiness(entry: MoneyEntry): Boolean = entry.business ?: (entry.account in businessAccounts)

    fun entries(month: MoneyMonth, business: Boolean): List<MoneyEntry> = byMonth[month].orEmpty().filter { isBusiness(it) == business }

    /** What [entries] of a month went to one [group], in shares. */
    fun shares(month: MoneyMonth, business: Boolean, group: String): List<MoneyShare> =
        entries(month, business).flatMap { it.shares }.filter { groupOf(it) == group }

    /** One month of the personal or the [business] accounts. */
    fun summary(month: MoneyMonth, business: Boolean): MoneySummary = summaries.getOrPut(month to business) {
        val entries = entries(month, business)
        val groups = entries.flatMap { it.shares }.groupBy(::groupOf)
            .map { (id, ones) -> MoneyGroup(id, ones.sumOf { it.rials }, ones.size) to ones.first() }
            .sortedByDescending { it.first.rials }
        val spending = groups.filter { (_, one) -> !one.entry.incoming && counts(one) }.map { it.first }
        val earning = groups.filter { (_, one) -> one.entry.incoming && counts(one) }.map { it.first }
        val counted = (spending + earning).mapTo(HashSet()) { it.id }
        MoneySummary(
            month = month,
            spent = spending.sumOf { it.rials },
            income = earning.sumOf { it.rials },
            spending = spending,
            earning = earning,
            other = groups.map { it.first }.filter { it.id !in counted },
            toLabel = entries.filter(::needsLabel).sortedByDescending { it.rials },
            unexplained = gaps.filter { it.month == month && it.account !in leftOut && (it.account in businessAccounts) == business }
                .groupBy { it.account }.mapValues { (_, ones) -> ones.sumOf { it.rials } }.filterValues { it != 0L },
        )
    }

    fun needsLabel(entry: MoneyEntry): Boolean = entry.category == null && entry.rials >= minimum(entry) && entry.account !in leftOut

    private fun minimum(entry: MoneyEntry): Long = if (entry.incoming) options.depositMinimumRials else options.minimumRials

    /** Where a share is counted: its category's id, or one of [MoneyGroup]'s. */
    fun groupOf(share: MoneyShare): String {
        val entry = share.entry
        return when {
            share.category != null -> share.category.id
            entry.incoming -> MoneyGroup.DEPOSITS
            entry.rials < options.minimumRials && entry.movement.kind == BankMovement.Kind.Transfer -> MoneyGroup.UNKNOWN
            entry.rials < options.minimumRials -> MoneyGroup.SMALL
            entry.movement.kind == BankMovement.Kind.Purchase -> MoneyGroup.PURCHASES
            else -> MoneyGroup.UNKNOWN
        }
    }

    private fun counts(share: MoneyShare): Boolean {
        val category = share.category ?: return groupOf(share).let { it == MoneyGroup.SMALL || it == MoneyGroup.PURCHASES }
        return category.counts || (options.countPeople && category.id == MoneyCategory.PEOPLE)
    }

    /** Spending so far by the end of each day of [month]; of one [group] when given. */
    fun spentByDay(month: MoneyMonth, business: Boolean, group: String? = null): LongArray {
        val days = LongArray(month.length(options.monthStart))
        for (entry in entries(month, business)) {
            if (entry.incoming) continue
            val spent = entry.shares.filter { counts(it) && (group == null || groupOf(it) == group) }.sumOf { it.rials }
            days[dayOf(entry.atMillis).coerceIn(days.indices)] += spent
        }
        for (i in 1 until days.size) days[i] += days[i - 1]
        return days
    }

    /** Whether the texts reach back to the start of [month]; a month they begin in the middle of compares with nothing. */
    fun isWhole(month: MoneyMonth): Boolean {
        val first = firstMonth ?: return false
        if (month != first) return month > first
        return dayOf(byMonth.getValue(first).minOf { it.atMillis }) < WHOLE_FROM_DAY
    }

    /** What a whole month before [month] usually came to, over the last [USUAL_MONTHS]; null with fewer than two. */
    fun usual(month: MoneyMonth, business: Boolean): Long? = (1..USUAL_MONTHS).map { month + -it }.filter(::isWhole)
        .takeIf { it.size >= 2 }?.map { summary(it, business).spent }?.average()?.toLong()

    /** Payments that come back about the same day each month, largest first, as of [month]. */
    fun regular(month: MoneyMonth, business: Boolean): List<MoneyRegular> {
        val recent = (0 until REGULAR_MONTHS).flatMap { entries(month + -it, business) }
            .filter { !it.incoming && it.category?.id != MoneyCategory.OWN && it.rials >= options.minimumRials }
        return recent.groupBy { MoneyRule.payeeKey(it.payee, it.card) ?: (it.account + "|" + it.rials) }.values.mapNotNull { ones ->
            val months = ones.groupBy(::monthOf)
            // Once a month, or it is only somewhere they go often.
            if (months.size < REGULAR_TIMES || months.values.any { it.size > 1 }) return@mapNotNull null
            val days = ones.map { dayOf(it.atMillis) }
            val amounts = ones.map { it.rials }
            if (days.max() - days.min() > REGULAR_DAYS || amounts.max() > amounts.min() * 3 / 2) return@mapNotNull null
            MoneyRegular(ones.maxBy { it.atMillis }, days.sorted()[days.size / 2] + 1)
        }.sortedByDescending { it.last.rials }
    }

    fun biggest(months: List<MoneyMonth>, business: Boolean, limit: Int = 5): List<MoneyEntry> = months.flatMap { entries(it, business) }
        .filter { one -> !one.incoming && one.shares.any(::counts) }.sortedByDescending { it.rials }.take(limit)

    /** What was paid or sent to [contact], newest first. */
    fun paidTo(contact: String, data: MoneyData): List<MoneyEntry> = entries.filter { !it.incoming && data.contactOf(it.payee, it.card) == contact }

    companion object {
        val EMPTY = MoneyBook(emptyList(), emptyList(), emptyList(), ZoneId.of("UTC"))
        private const val WHOLE_FROM_DAY = 3
        private const val USUAL_MONTHS = 5
        private const val REGULAR_MONTHS = 4
        private const val REGULAR_TIMES = 3
        private const val REGULAR_DAYS = 6
    }
}

/** A payment that comes back every month: the [last] one, and about which [day] of the month. */
data class MoneyRegular(val last: MoneyEntry, val day: Int)

/** Makes a [MoneyBook] of bank texts, and guesses labels. Pure. */
object MoneyBooks {
    /** One bank text and where it is on the phone. */
    data class Record(val messageId: Long, val threadId: Long, val address: String, val atMillis: Long, val text: BankText)

    fun build(records: List<Record>, data: MoneyData, zone: ZoneId, options: MoneyOptions = MoneyOptions()): MoneyBook {
        val sorted = records.sortedWith(compareBy({ it.atMillis }, { it.messageId }))
        val moves = withoutRepeats(sorted.mapNotNull { r -> (r.text as? BankMovement)?.let { Move(r, it) } })
        val codes = linkCodes(moves, sorted)
        val own = ownMoves(moves)
        val settled = settlements(moves)
        val categories = data.categories.associateBy { it.id }
        val known = Known(data)

        val entries = moves.map { move ->
            val mark = data.marks[move.key]
            val code = codes[move]
            val payee = mark?.name ?: code?.payee ?: mark?.payee
            val card = code?.card ?: mark?.card
            val m = move.movement
            fun fitting(id: String?) = id?.let(categories::get)?.takeIf { it.fits(m.incoming) }
            val parts = mark?.parts.orEmpty().mapNotNull { part -> fitting(part.category)?.let { it to part.rials } }
                .takeIf { it.size > 1 && it.size == mark?.parts?.size && it.sumOf { (_, rials) -> rials } == m.rials }.orEmpty()
            val said = parts.maxByOrNull { it.second }?.first ?: fitting(mark?.category)
            val found = if (said == null && move !in own) known.of(m, payee, card) else null
            val told = if (said == null && found == null && !known.asks(m, payee, card)) {
                fitting(
                    when {
                        move in own -> MoneyCategory.OWN
                        move in settled && options.autoSales -> MoneyCategory.SALES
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
                who = data.link(payee, card)?.title,
                category = said ?: found?.first ?: told,
                by = when {
                    said != null -> MoneyEntry.By.User
                    found != null -> found.second
                    told != null -> MoneyEntry.By.Text
                    else -> null
                },
                note = mark?.note,
                parts = parts,
                business = mark?.business,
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
                name = data.accountNames[key],
                leftOut = key in data.leftOut,
            )
        }.sortedWith(compareBy({ it.bank }, { -it.movements }))
        return MoneyBook(entries.asReversed(), accounts, byAccount.flatMap { (key, ones) -> gaps(key, ones, zone, options.monthStart) }, zone, options)
    }

    /** What a text settles by itself; null leaves the question to the user. */
    fun automatic(movement: BankMovement): String? = when (movement.kind) {
        BankMovement.Kind.Bill -> MoneyCategory.BILLS.takeIf { !movement.incoming }
        BankMovement.Kind.Fee -> MoneyCategory.FEES.takeIf { !movement.incoming }
        BankMovement.Kind.Interest -> MoneyCategory.INTEREST.takeIf { movement.incoming }
        else -> null
    }

    /** The label [movement] gets by itself: from the user's rules, then the last one for this shop or card, then its text. */
    fun filledIn(movement: BankMovement, payee: String?, card: String?, data: MoneyData): MoneyCategory? {
        val known = Known(data)
        known.of(movement, payee, card)?.let { return it.first }
        if (known.asks(movement, payee, card)) return null
        return automatic(movement)?.let { id -> data.categories.firstOrNull { it.id == id } }
    }

    /** How often an amount left (or reached) this account before [atMillis]; what an amount's rule is offered for. */
    fun timesBefore(entry: MoneyEntry, book: MoneyBook): Int =
        book.entries.count { it.atMillis < entry.atMillis && it.account == entry.account && it.incoming == entry.incoming && it.rials == entry.rials }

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
        val fitting = data.categories.filter { it.fits(incoming) && !it.hidden }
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

    /** What the user settled for shops, cards and amounts, by rule or by the latest label. */
    private class Known(private val data: MoneyData) {
        private val categories = data.categories.associateBy { it.id }
        private val shops = HashMap<String, String>()
        private val cards = LinkedHashMap<String, String>()
        private val contacts = data.rules.filter { it.kind == MoneyRule.Kind.Contact }.associateBy { it.key }
        private val amounts = data.rules.filter { it.kind == MoneyRule.Kind.Amount }.associateBy { it.key }

        init {
            for (mark in data.marks.values.sortedBy { it.updatedAtMillis }) {
                // A split says nothing about the next payment.
                val category = mark.category?.takeIf { it in categories && mark.parts.isEmpty() } ?: continue
                if (MovementKey.parse(mark.key)?.incoming != false) continue
                (mark.name ?: mark.payee)?.let { shops[MoneyRule.shopKey(it)] = category }
                mark.card?.let { cards[it] = category }
            }
        }

        private fun contact(payee: String?, card: String?): MoneyRule? =
            if (contacts.isEmpty()) null else data.contactOf(payee, card)?.let(contacts::get)

        /** The user wants to be asked about this shop or person every time. */
        fun asks(movement: BankMovement, payee: String?, card: String?): Boolean =
            !movement.incoming && contact(payee, card)?.category == MoneyRule.ASK

        fun of(movement: BankMovement, payee: String?, card: String?): Pair<MoneyCategory, MoneyEntry.By>? {
            fun fitting(id: String?) = id?.let(categories::get)?.takeIf { it.fits(movement.incoming) }
            if (!movement.incoming) {
                val rule = contact(payee, card)
                if (rule?.category == MoneyRule.ASK) return null
                fitting(rule?.category)?.let { return it to MoneyEntry.By.Rule }
            }
            amounts[MoneyRule.amountKey(MovementKey.accountOf(movement), movement.incoming, movement.rials)]
                ?.let { fitting(it.category) }?.let { return it to MoneyEntry.By.Rule }
            if (movement.incoming) return null
            val last = payee?.let { shops[MoneyRule.shopKey(it)] } ?: card?.let { one ->
                cards[one] ?: cards.entries.lastOrNull { BankCard.same(it.key, one) }?.value
            }
            return fitting(last)?.let { it to MoneyEntry.By.Remembered }
        }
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
    private fun gaps(account: String, moves: List<Move>, zone: ZoneId, start: Int): List<MoneyBook.Gap> = moves.zipWithNext().mapNotNull { (a, b) ->
        val was = a.movement.balance ?: return@mapNotNull null
        val before = b.movement.balanceBefore ?: return@mapNotNull null
        if (before == was) null else MoneyBook.Gap(account, MoneyMonth.of(b.record.atMillis, zone, start), before - was)
    }

    private fun minuteOfDay(millis: Long): Int = (Math.floorMod(millis + IRAN_OFFSET_MILLIS, DAY_MILLIS) / 60_000L).toInt()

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
