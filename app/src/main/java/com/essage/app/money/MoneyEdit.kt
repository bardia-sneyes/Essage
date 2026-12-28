package com.essage.app.money

import com.essage.core.data.MoneyStore
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyEntry
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule

/**
 * What the label editor changes about one movement. Nothing is kept until Save; what the user left
 * as it was isn't written, so a rule or an earlier label goes on filling it in.
 */
internal data class MoneyEdit(
    val category: String?,
    /** Over several categories: the first gets what the others leave, so they always add up. */
    val split: List<Share> = emptyList(),
    /** The user asked to split it, whether or not there are shares yet. */
    val splitting: Boolean = false,
    val note: String = "",
    /** The user's name for the shop or person; blank leaves the bank's. */
    val name: String = "",
    /** Whose shop or card it is: a conversation's key. */
    val contact: String? = null,
    /** Null follows the account. */
    val business: Boolean? = null,
    /** The same amount from the same account gets this label by itself from now on. */
    val always: Boolean = false,
) {
    /** [tomans] as typed; not used for the first share. */
    data class Share(val category: String, val tomans: String = "")

    val splits: Boolean get() = splitting || split.isNotEmpty()

    /** What the first share is left with. */
    fun rest(rials: Long): Long = rials - split.drop(1).sumOf { TomansField.rials(it.tomans) }

    fun parts(rials: Long): List<MoneyPart> =
        split.mapIndexed { i, share -> MoneyPart(share.category, if (i == 0) rest(rials) else TomansField.rials(share.tomans)) }

    /** A split needs two shares, none of them empty. */
    fun canSave(rials: Long): Boolean = !splits || (split.size > 1 && parts(rials).all { it.rials > 0 })

    /** A tap on [category]: chosen, or while splitting, one more share or one less. */
    fun picked(category: String, mayClear: Boolean): MoneyEdit = when {
        !splits -> copy(category = category.takeUnless { it == this.category && mayClear })
        split.any { it.category == category } -> copy(split = split.filter { it.category != category })
        else -> copy(split = split + Share(category))
    }

    fun startSplit(): MoneyEdit = copy(splitting = true, split = listOfNotNull(category?.let { Share(it) }))

    fun endSplit(): MoneyEdit = copy(splitting = false, split = emptyList(), category = split.firstOrNull()?.category ?: category)

    /** Writes what differs from [before], how the editor opened. */
    suspend fun save(store: MoneyStore, entry: MoneyEntry, before: MoneyEdit) {
        val key = entry.key
        if (splits) {
            if (parts(entry.rials) != before.parts(entry.rials)) store.split(key, parts(entry.rials))
        } else if (category != before.category || before.splits) {
            store.label(listOf(key), category)
        }
        if (note.trim() != before.note) store.note(key, note.trim())
        if (business != before.business) store.setSide(key, business)
        if (name.trim() != before.name || contact != before.contact) saveWho(store, entry, store.current())
        if (always != before.always || (always && category != before.category)) {
            if (always && category != null && !splits) {
                store.putRules(listOf(MoneyRule(MoneyRule.Kind.Amount, amountKey(entry), category)))
            } else if (!always) {
                store.removeRule(MoneyRule.Kind.Amount, amountKey(entry))
            }
        }
    }

    private suspend fun saveWho(store: MoneyStore, entry: MoneyEntry, data: MoneyData) {
        val called = name.trim().ifEmpty { null }
        val payee = payeeKey(entry, data)
        when {
            // The bank named nobody: the name is this payment's own.
            payee == null -> store.name(entry.key, called)
            called == null && contact == null -> store.removeRule(MoneyRule.Kind.Payee, payee)
            else -> store.putRules(listOf(MoneyRule(MoneyRule.Kind.Payee, payee, contact = contact, title = called)))
        }
    }

    companion object {
        fun amountKey(entry: MoneyEntry): String = MoneyRule.amountKey(entry.account, entry.incoming, entry.rials)

        /** What the bank named, whose name and owner can be kept for every payment to it; null when it named nobody. */
        fun payeeKey(entry: MoneyEntry, data: MoneyData): String? =
            if (data.marks[entry.key]?.name != null) null else MoneyRule.payeeKey(entry.payee, entry.card)

        /** [entry] as it is now. */
        fun of(entry: MoneyEntry, data: MoneyData): MoneyEdit {
            val link = if (payeeKey(entry, data) != null) data.link(entry.payee, entry.card) else null
            return MoneyEdit(
                category = entry.category?.id,
                split = entry.parts.mapIndexed { i, (category, rials) -> Share(category.id, if (i == 0) "" else (rials / 10).toString()) },
                note = entry.note.orEmpty(),
                name = data.marks[entry.key]?.name ?: link?.title.orEmpty(),
                contact = link?.contact,
                business = entry.business,
                always = data.rule(MoneyRule.Kind.Amount, amountKey(entry)) != null,
            )
        }
    }
}
