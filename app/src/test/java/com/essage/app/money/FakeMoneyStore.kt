package com.essage.app.money

import com.essage.core.data.MoneyStore
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyData
import com.essage.core.intelligence.MoneyLook
import com.essage.core.intelligence.MoneyMark
import com.essage.core.intelligence.MoneyPart
import com.essage.core.intelligence.MoneyRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** What the user said about their money, in memory. */
class FakeMoneyStore(start: MoneyData = MoneyData()) : MoneyStore {
    val data = MutableStateFlow(start)

    override fun changes(): Flow<MoneyData> = data
    override fun current() = data.value

    private fun mark(key: String, change: (MoneyMark) -> MoneyMark) =
        data.update { it.copy(marks = it.marks + (key to change(it.marks[key] ?: MoneyMark(key)))) }

    override suspend fun label(movements: Collection<String>, category: String?) =
        movements.forEach { key -> mark(key) { it.copy(category = category, parts = emptyList()) } }
    override suspend fun remember(movement: String, payee: String?, card: String?) = mark(movement) { it.copy(payee = payee, card = card) }
    override suspend fun note(movement: String, note: String?) = mark(movement) { it.copy(note = note?.ifBlank { null }) }
    override suspend fun split(movement: String, parts: List<MoneyPart>) = mark(movement) { it.copy(category = parts.first().category, parts = parts) }
    override suspend fun name(movement: String, name: String?) = mark(movement) { it.copy(name = name?.ifBlank { null }) }
    override suspend fun setSide(movement: String, business: Boolean?) = mark(movement) { it.copy(business = business) }
    override suspend fun setBusiness(account: String, business: Boolean) = data.update { it.copy(business = it.business + (account to business)) }
    override suspend fun nameAccount(account: String, name: String?) =
        data.update { it.copy(accountNames = if (name.isNullOrBlank()) it.accountNames - account else it.accountNames + (account to name)) }
    override suspend fun leaveOut(account: String, leftOut: Boolean) =
        data.update { it.copy(leftOut = if (leftOut) it.leftOut + account else it.leftOut - account) }
    override suspend fun addCategory(name: String, incoming: Boolean): MoneyCategory? = null
    override suspend fun removeCategory(id: String) = Unit
    override suspend fun setLooks(looks: Collection<MoneyLook>) = data.update { it.copy(looks = it.looks + looks.associateBy { look -> look.id }) }
    override suspend fun mergeCategory(from: String, into: String) = Unit
    override suspend fun putRules(rules: Collection<MoneyRule>) = data.update { now ->
        now.copy(rules = now.rules.filter { old -> rules.none { it.kind == old.kind && it.key == old.key } } + rules)
    }
    override suspend fun removeRule(kind: MoneyRule.Kind, key: String) = data.update { now -> now.copy(rules = now.rules.filterNot { it.kind == kind && it.key == key }) }
    override suspend fun clearLabels() = data.update { now -> now.copy(marks = now.marks.mapValues { it.value.copy(category = null, parts = emptyList()) }) }
}
