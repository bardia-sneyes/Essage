package com.essage.core.data

import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import kotlinx.coroutines.flow.Flow

/**
 * What the user said about their money: labels and notes on movements, which accounts are a
 * business's, and categories of their own. The movements themselves are never stored; they are read
 * from the bank texts each time. Movements are named by [com.essage.core.intelligence.MovementKey].
 */
interface MoneyStore {

    /** Everything stored, re-emitted on every change. */
    fun changes(): Flow<MoneyData>

    /** Reads the database on first use; call off the main thread. */
    fun current(): MoneyData

    /** Gives [movements] a [category], or takes it away with null. */
    suspend fun label(movements: Collection<String>, category: String?)

    /** Keeps the shop or card a payment's code named: the code's text may be deleted soon. */
    suspend fun remember(movement: String, payee: String?, card: String?)

    /** A blank [note] removes it. */
    suspend fun note(movement: String, note: String?)

    suspend fun setBusiness(account: String, business: Boolean)

    /** The new category, or the one that already has this name and side. Null for a blank name. */
    suspend fun addCategory(name: String, incoming: Boolean): MoneyCategory?

    /** Movements under it have no label again. */
    suspend fun removeCategory(id: String)
}
