package com.essage.app.bank

import androidx.compose.runtime.Immutable
import com.essage.app.money.MoneyAsk
import com.essage.core.intelligence.BankMovement
import com.essage.core.telephony.Brand

/** How a bank is shown: its name, and its logo when business names are on. */
@Immutable
data class BankFace(val name: String, val brand: Brand? = null)

/** What the code popup adds for a code that approves a payment. */
@Immutable
data class PaymentInfo(
    val rials: Long,
    val payee: String?,
    /** Last four digits of the card the money goes to. */
    val card: String?,
    /** When the bank stops taking the code, on [android.os.SystemClock.uptimeMillis]'s clock; null when it doesn't say. */
    val expiresAtUptime: Long? = null,
    /** The text with the code, so its receipt can take the popup over. */
    val messageId: Long = -1L,
)

/** A popup about money. Amounts are in rials. */
@Immutable
sealed interface MoneyCard {
    /** The texts it tells about. */
    val messageIds: Set<Long>

    /** The text with the code that approved it, whose popup this card may take over. */
    val codeMessageId: Long? get() = null

    /** Money in or out of one account. */
    data class Movement(
        override val messageIds: Set<Long>,
        val bank: BankFace,
        val incoming: Boolean,
        val rials: Long,
        val before: Long?,
        val after: Long?,
        val kind: BankMovement.Kind,
        /** Known when the payment's code said so. */
        val payee: String? = null,
        val card: String? = null,
        override val codeMessageId: Long? = null,
        /** What it was for, to tap; null with Money off or for a small amount. */
        val ask: MoneyAsk? = null,
    ) : MoneyCard

    /** One move between two of the user's own accounts, told by both banks. */
    data class Moved(
        override val messageIds: Set<Long>,
        val from: BankFace,
        val to: BankFace,
        val rials: Long,
        val fromAfter: Long?,
        val toAfter: Long?,
        override val codeMessageId: Long? = null,
    ) : MoneyCard

    /** What came in while the phone lay locked at night. */
    data class Overnight(override val messageIds: Set<Long>, val accounts: List<Account>) : MoneyCard {
        data class Account(val bank: BankFace, val rials: Long, val count: Int, val before: Long?, val after: Long?)

        val rials: Long get() = accounts.sumOf { it.rials }
        val count: Int get() = accounts.sumOf { it.count }
    }

    /** Payments made while the phone was locked that have no label yet. */
    data class Missed(override val messageIds: Set<Long>, val rials: Long) : MoneyCard {
        val count: Int get() = messageIds.size
    }
}
