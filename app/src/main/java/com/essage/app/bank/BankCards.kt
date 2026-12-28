package com.essage.app.bank

import android.content.Context
import android.os.SystemClock
import com.essage.app.EssageApp
import com.essage.app.R
import com.essage.app.money.MoneyAsk
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankCode
import com.essage.core.intelligence.BankLinks
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.BankText
import com.essage.core.intelligence.BankTexts
import com.essage.core.intelligence.MoneyBooks
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MovementKey
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Message
import com.essage.core.telephony.Recipient

/**
 * Turns a bank's text into what its popup shows (Settings > Codes > Bank cards).
 *
 * Nothing is remembered between texts: which code a payment belongs to, and which two texts are one
 * move between the user's own accounts, is worked out from the last few minutes of the message store.
 */
class BankCards(private val app: EssageApp) {
    /** What [sms] says, or null: cards are off, the sender is no known bank, or it isn't about money. */
    fun read(sms: IncomingSms): BankText? {
        if (!app.settings.current.bankCards || sms.isMms || sms.isFlash) return null
        return BankTexts.read(sms.address, sms.body)
    }

    /** What the popup for [code] adds about the payment it approves. */
    internal fun payment(sms: IncomingSms, code: BankCode): PaymentInfo = PaymentInfo(
        rials = code.rials,
        payee = app.money.nameOf(code.payee, code.card) ?: code.payee,
        card = code.card,
        expiresAtUptime = code.millisLeft(System.currentTimeMillis())?.let { SystemClock.uptimeMillis() + it },
        messageId = sms.messageId,
    )

    /** A saved contact keeps the user's name for it; otherwise the bank's own, with its logo when there is one. */
    internal fun face(bank: Bank, sender: Recipient): BankFace =
        BankFace(sender.displayName ?: app.getString(MoneyText.name(bank)), sender.brand)

    /** The card for [movement], joined with the texts just before it that belong to it. */
    internal suspend fun card(sms: IncomingSms, movement: BankMovement, sender: Recipient): MoneyCard {
        val one = BankLinks.Dated(movement, sms.dateMillis, sms.messageId, sms.address)
        val recent = app.telephony.repository
            .incomingSmsBefore(Long.MAX_VALUE, MAX_RECENT, sms.dateMillis - BankLinks.CODE_WINDOW_MILLIS, -1L)
            .filter { it.id != sms.messageId }
            .mapNotNull(::dated)
        val codes = recent.mapNotNull { it.of<BankCode>() }
        val other = BankLinks.otherSide(one, recent.mapNotNull { it.of<BankMovement>() })
        if (other != null) {
            val (from, to) = if (movement.incoming) other to one else one to other
            val sameBank = from.value.bank == to.value.bank
            suspend fun side(of: BankLinks.Dated<BankMovement>): BankFace {
                val recipient = if (of === one) sender else app.telephony.repository.recipient(of.address)
                return face(of.value.bank, recipient).let { if (sameBank) it.numbered(app, of.value.account) else it }
            }
            return MoneyCard.Moved(
                messageIds = setOf(one.messageId, other.messageId),
                from = side(from),
                to = side(to),
                rials = movement.rials,
                fromAfter = from.value.balance,
                toAfter = to.value.balance,
                codeMessageId = BankLinks.codeFor(from, codes)?.messageId,
            )
        }
        val code = BankLinks.codeFor(one, codes)
        val ask = app.money.ask(movement, sms.dateMillis, code?.value?.payee, code?.value?.card)
        val settings = app.settings.current
        return MoneyCard.Movement(
            messageIds = setOf(sms.messageId),
            bank = face(movement.bank, sender),
            incoming = movement.incoming,
            rials = movement.rials,
            before = movement.balanceBefore,
            after = movement.balance,
            kind = movement.kind,
            payee = app.money.nameOf(code?.value?.payee, code?.value?.card) ?: code?.value?.payee,
            card = code?.value?.card,
            codeMessageId = code?.messageId,
            ask = ask.takeIf { settings.moneyAskOnCard },
            askLater = settings.moneyAskAtUnlock && !movement.incoming && ask != null && ask.chosen == null,
        )
    }

    /**
     * The card for the payments [wanted] out of [messages] that still have no label: one asks what it
     * was for, more lead to the list. Null when nothing is left to ask.
     */
    internal suspend fun missed(messages: List<Message>, wanted: Set<Long>): MoneyCard? {
        if (!app.money.enabled || !app.settings.current.moneyAskAtUnlock) return null
        val moves = messages.mapNotNull(::dated).mapNotNull { it.of<BankMovement>() }
        val marks = app.money.store.current().marks
        val cards = moves.filter { it.messageId in wanted && !it.value.incoming && BankLinks.otherSide(it, moves) == null }.mapNotNull { one ->
            val movement = one.value
            val mark = marks[MovementKey.of(movement, one.atMillis).toString()]
            val ask = app.money.ask(movement, one.atMillis, mark?.payee, mark?.card)?.takeIf { it.chosen == null } ?: return@mapNotNull null
            MoneyCard.Movement(
                messageIds = setOf(one.messageId),
                bank = face(movement.bank, app.telephony.repository.recipient(one.address)),
                incoming = false,
                rials = movement.rials,
                before = movement.balanceBefore,
                after = movement.balance,
                kind = movement.kind,
                payee = app.money.nameOf(mark?.payee, mark?.card) ?: mark?.payee,
                card = mark?.card,
                ask = ask,
            )
        }
        return if (cards.size > 1) MoneyCard.Missed(cards.flatMapTo(HashSet()) { it.messageIds }, cards.sumOf { it.rials }) else cards.singleOrNull()
    }

    /** One card for the deposits among [messages], an account at a time; null when there are none. */
    internal suspend fun overnight(messages: List<Message>): MoneyCard.Overnight? {
        val deposits = messages.mapNotNull(::dated).mapNotNull { it.of<BankMovement>() }.filter { it.value.incoming }
            .sortedWith(compareBy({ it.atMillis }, { it.messageId }))
        if (deposits.isEmpty()) return null
        val accounts = deposits.groupBy { it.value.bank to it.value.account }
        val twice = accounts.keys.groupingBy { it.first }.eachCount().filterValues { it > 1 }.keys
        return MoneyCard.Overnight(
            messageIds = deposits.mapTo(HashSet()) { it.messageId },
            accounts = accounts.map { (key, ones) ->
                val (bank, account) = key
                val face = face(bank, app.telephony.repository.recipient(ones.first().address))
                val sum = ones.sumOf { it.value.rials }
                val after = ones.last().value.balance
                MoneyCard.Overnight.Account(
                    bank = if (bank in twice) face.numbered(app, account) else face,
                    rials = sum,
                    count = ones.size,
                    // Something else may have moved in between: then only the last balance is sure.
                    before = ones.first().value.balanceBefore?.takeIf { it + sum == after },
                    after = after,
                )
            },
            ask = if (accounts.size == 1) app.money.askDeposits(deposits.map { MovementKey.of(it.value, it.atMillis).toString() }) else null,
        )
    }

    /**
     * Whether [card] is worth a popup: the smallest withdrawal that gets one is the user's choice.
     * The receipt of a code still on screen always is ([codeOnScreen]), it only finishes that card.
     */
    internal fun popsUp(card: MoneyCard, codeOnScreen: Boolean): Boolean =
        codeOnScreen || card !is MoneyCard.Movement || card.incoming || card.rials >= app.settings.current.bankMinimum.rials

    private fun dated(message: Message): BankLinks.Dated<BankText>? =
        BankTexts.read(message.address, message.body)?.let { BankLinks.Dated(it, message.dateMillis, message.id, message.address) }

    companion object {
        /** A made-up payment for Settings > Test bank card. */
        internal fun sample(context: Context, asks: Boolean = false): MoneyCard = MoneyCard.Movement(
            messageIds = emptySet(),
            bank = BankFace(context.getString(MoneyText.name(Bank.Saman))),
            incoming = false,
            rials = 12_400_000,
            before = 186_000_000,
            after = 173_600_000,
            kind = BankMovement.Kind.Purchase,
            payee = context.getString(R.string.bank_sample_shop),
            // No key: the sample is no movement, so its label is kept nowhere.
            ask = MoneyData().takeIf { asks }?.let { data ->
                val offered = MoneyBooks.offered(incoming = false, data)
                MoneyAsk(keys = emptyList(), suggested = offered.take(3), all = offered)
            },
        )

        private const val MAX_RECENT = 100
    }
}

private inline fun <reified T : BankText> BankLinks.Dated<BankText>.of(): BankLinks.Dated<T>? =
    (value as? T)?.let { BankLinks.Dated(it, atMillis, messageId, address) }

/** Two accounts at one bank are told apart by their last digits. */
private fun BankFace.numbered(context: Context, account: String): BankFace {
    // Some banks (Blu) never say which account.
    val ending = account.filter(Char::isDigit).takeLast(4).ifEmpty { return this }
    return copy(name = context.getString(R.string.bank_account_ending, name, MoneyText.digits(context, ending)))
}
