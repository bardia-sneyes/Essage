package com.essage.core.data

import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
import kotlinx.coroutines.flow.Flow

/**
 * What the user said about their money: labels, splits and notes on movements, their accounts, their
 * categories, and what they settled once for a shop, a person or an amount. The movements themselves are never stored; they are read
 * from the bank texts each time. Movements are named by [com.essage.core.intelligence.MovementKey].
 */
interface MoneyStore {

    /** Everything stored, re-emitted on every change. */
    fun changes(): Flow<MoneyData>

    /** Reads the database on first use; call off the main thread. */
    fun current(): MoneyData

    /** Gives [movements] a [category], or takes it away with null. A split one is whole again. */
    suspend fun label(movements: Collection<String>, category: String?)

    /** Keeps the shop or card a payment's code named: the code's text may be deleted soon. */
    suspend fun remember(movement: String, payee: String?, card: String?)

    /** A blank [note] removes it. */
    suspend fun note(movement: String, note: String?)

    /** Splits a movement; [parts] add up to its amount. */
    suspend fun split(movement: String, parts: List<MoneyPart>)

    /** What the user calls the shop or person; blank goes back to what the bank said. */
    suspend fun name(movement: String, name: String?)

    /** Whose money this one was; null follows its account. */
    suspend fun setSide(movement: String, business: Boolean?)

    suspend fun setBusiness(account: String, business: Boolean)

    /** Blank goes back to the bank's name. */
    suspend fun nameAccount(account: String, name: String?)

    /** Whether [account] is in the totals. */
    suspend fun leaveOut(account: String, leftOut: Boolean)

    /** The new category, or the one that already has this name and side. Null for a blank name. */
    suspend fun addCategory(name: String, incoming: Boolean): MoneyCategory?

    /** Movements under it have no label again. */
    suspend fun removeCategory(id: String)

    /** How categories are named, drawn, ordered and limited. */
    suspend fun setLooks(looks: Collection<MoneyLook>)

    /** Files everything under [from], rules too, under [into]; an own category then goes, a built-in one hides. */
    suspend fun mergeCategory(from: String, into: String)

    /** Adds rules, in place of those for the same thing. */
    suspend fun putRules(rules: Collection<MoneyRule>)

    suspend fun removeRule(kind: MoneyRule.Kind, key: String)

    /** Takes every label and split away; notes, names and rules stay. */
    suspend fun clearLabels()
}
