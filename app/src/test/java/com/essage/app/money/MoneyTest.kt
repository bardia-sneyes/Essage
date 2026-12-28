package com.essage.app.money

import android.app.Application
import android.content.Context
import com.essage.app.bank.BankFace
import com.essage.app.settings.AppSettings
import com.essage.app.settings.BankMinimum
import com.essage.core.intelligence.Bank
import com.essage.core.intelligence.BankMovement
import com.essage.core.intelligence.MoneyCategory
import com.essage.core.intelligence.MoneyRule
import com.essage.core.intelligence.MovementKey
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.IncomingSms
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Made-up texts, shops, accounts and amounts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class MoneyTest {
    private val settings = MutableStateFlow(AppSettings())
    private val texts = ArrayList<Message>()
    private val asked = ArrayList<Collection<Long>>()

    private val store = FakeMoneyStore()

    private fun talk(id: Long, address: String) = Conversation(id, listOf(Recipient(address, null, null)), "", 0, 0)
    private val people = ArrayList<Conversation>()
    private val conversations get() = people + listOf(talk(1, SAMAN), talk(2, "+989120000000"))

    private val repository = object : MessagesRepository by unused() {
        override fun conversations(): Flow<List<Conversation>> = flowOf(conversations)
        override suspend fun incomingSmsIn(threadIds: Collection<Long>) = texts.filter { it.threadId in threadIds }.also { asked += threadIds }
        override suspend fun incomingSmsBefore(beforeMillis: Long, limit: Int, afterMillis: Long, afterId: Long) = texts.filter { it.dateMillis > afterMillis }
    }

    private fun unused() = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MessagesRepository::class.java)) { _, m, _ -> error("Not expected: ${m.name}") } as MessagesRepository

    private val money = Money(
        repository = repository,
        store = { store },
        settings = settings,
        face = { bank, _ -> BankFace(bank.name) },
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences("money-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() },
        canRead = { true },
    )

    private fun text(body: String, at: Long, thread: Long = 1) =
        Message(texts.size + 1L, thread, SAMAN, body, at, Direction.Incoming, MessageStatus.Received, true, false, -1).also(texts::add)

    private fun paid(rials: String) = "بانک سامان\nبرداشت مبلغ $rials خرید\nاز 111-222-333333-1\nمانده 173,600,000\n1405/1/2\n10:20"
    private fun code(rials: String) = "بانک سامان\nخرید\nکتاب‌فروشی برگ\nمبلغ $rials ریال\nرمز 482913"
    private fun movement(rials: Long, incoming: Boolean = false) = BankMovement(Bank.Saman, "1", incoming, rials, null, BankMovement.Kind.Other)

    @Test
    fun onlyBankThreadsAreRead() = runBlocking {
        text(paid("12,400,000"), NOW)
        text(paid("9,000,000"), NOW, thread = 2)
        val state = money.state.first()
        assertEquals(listOf(12_400_000L), state.book.entries.map { it.rials })
        assertEquals(listOf(listOf(1L)), asked.map { it.toList() })
        assertEquals("Saman", state.faces[Bank.Saman]?.name)
    }

    /** The unlock's card leads to payments the last book read can't have. */
    @Test
    fun theFirstBookReadHasTheLatestTexts() = runBlocking {
        text(paid("12,400,000"), NOW)
        money.state.first()
        text(paid("30,000,000"), NOW + 40L * 86_400_000)
        assertEquals("the last one read is behind", 1, money.latest?.book?.entries?.size)
        assertEquals(2, money.state.first().book.entries.size)
    }

    @Test
    fun offItReadsAsksAndKeepsNothing() = runBlocking {
        settings.update { it.copy(money = false) }
        text(code("12,400,000"), NOW - 1_000)
        val paid = text(paid("12,400,000"), NOW)
        assertTrue(money.state.first().book.entries.isEmpty())
        assertTrue(asked.isEmpty())
        assertNull(money.ask(movement(50_000_000), NOW, null, null))
        money.arrived(IncomingSms(paid.id, 1, SAMAN, paid.body, NOW, 1))
        assertTrue(store.data.value.marks.isEmpty())
        assertFalse(money.available(flowOf(conversations)).first())
    }

    @Test
    fun theWayInIsThereOnceABankHasTexted() = runBlocking {
        assertFalse(money.available(flowOf(listOf(talk(2, "+989120000000")))).first())
        assertTrue(money.available(flowOf(conversations)).first())
    }

    @Test
    fun asksFromTheMinimumOn() {
        assertNull(money.ask(movement(4_999_990), NOW, null, null))
        val ask = money.ask(movement(5_000_000), NOW, null, null)!!
        assertEquals(3, ask.suggested.size)
        assertNull(ask.chosen)
        assertTrue(ask.all.none { it.side == MoneyCategory.Side.In })
        settings.update { it.copy(moneyMinimum = BankMinimum.Every) }
        assertTrue(money.ask(movement(10), NOW, null, null) != null)
    }

    @Test
    fun aDepositIsOfferedSalaryAndSalesButNeverFiledAsIncomeByItself() {
        val ask = money.ask(movement(50_000_000, incoming = true), NOW, null, null)!!
        assertTrue(ask.suggested.map { it.id }.containsAll(listOf("sales", "salary")))
        assertNull(ask.chosen)
    }

    @Test
    fun aShopLabelledOnceIsFilledInTheNextTime() = runBlocking {
        text(code("12,400,000"), NOW - 1_000)
        val paid = text(paid("12,400,000"), NOW)
        money.arrived(IncomingSms(paid.id, 1, SAMAN, paid.body, NOW, 1))
        val key = store.data.value.marks.keys.single()
        assertEquals("the name a stored text gets later", money.state.first().book.entries.single().key, key)
        assertEquals("کتاب‌فروشی برگ", store.data.value.marks[key]?.payee)
        store.label(listOf(key), "shopping")
        assertEquals("shopping", money.ask(movement(8_000_000), NOW + 1, "کتاب‌فروشی برگ", null)?.chosen?.id)
        assertEquals(NOW, MovementKey.parse(key)?.atMillis)
    }

    /** What the settings of a shop's conversation set is what the next bank card does. */
    @Test
    fun aContactsRuleAnswersTheNextCard() = runBlocking {
        text(code("12,400,000"), NOW - 1_000)
        text(paid("12,400,000"), NOW)
        fun ask() = money.ask(movement(8_000_000), NOW + 1, "کتاب‌فروشی برگ", null)!!
        suspend fun contact() = MoneyOfContact(SHOP, "Barg", money.state.first())
        val payee = contact().others.single()
        contact().link(store, payee)
        assertEquals(1, contact().linked.size)
        assertEquals(12_400_000L, contact().paid.single().rials)

        contact().setRule(store, "home")
        assertEquals("home", ask().chosen?.id)
        contact().setRule(store, MoneyRule.ASK)
        val old = listOf(money.state.first().book.entries.single().key)
        money.keepPayees(old)
        store.label(old, "shopping")
        assertNull("asks, whatever the last one was", ask().chosen)
        contact().setRule(store, null)
        assertEquals("shopping", ask().chosen?.id)

        contact().unlink(store, contact().linked.single())
        assertTrue(contact().linked.isEmpty())
        assertTrue(contact().paid.isEmpty())
    }

    /** A brand's shop is its own without a word from the user; one word undoes it for good. */
    @Test
    fun aBrandsShopIsLinkedByItselfUntilUnlinked() = runBlocking {
        text(code("12,400,000"), NOW - 1_000)
        text(paid("12,400,000"), NOW)
        people += Conversation(3, listOf(Recipient(SHOP, "کتاب‌فروشی برگ", null)), "", 0, 0)
        val one = MoneyOfContact(SHOP, "Barg", money.state.first())
        assertEquals(1, one.linked.size)
        one.setRule(store, "fun")
        assertEquals("the card reads only what is stored", "fun", money.ask(movement(8_000_000), NOW + 1, "کتاب‌فروشی برگ", null)?.chosen?.id)
        one.unlink(store, one.linked.single())
        assertTrue(MoneyOfContact(SHOP, "Barg", money.state.first()).linked.isEmpty())
    }

    @Test
    fun theMonthCountsThePaymentJustLabelled() = runBlocking {
        text(paid("12,400,000"), NOW)
        text(paid("6,000,000"), NOW + 1_000)
        val keys = money.state.first().book.entries.map { it.key }
        store.label(keys, "home")
        assertEquals(18_400_000L, money.monthOf(keys.first(), "home")?.second)
        settings.update { it.copy(money = false) }
        assertNull(money.monthOf(keys.first(), "home"))
    }

    private companion object {
        const val SHOP = "barg"
        const val SAMAN = "+989999920000"
        const val NOW = 1_796_000_000_000L
    }
}
