package com.essage.core.intelligence

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every bank text, shop, account and amount here is made up. */
class MoneyBookTest {
    private val iran = ZoneId.of("Asia/Tehran")
    private var ids = 0L
    private val azar = MoneyMonth(1405, 9)

    private fun at(day: Int, hour: Int, minute: Int = 0, second: Int = 0) =
        LocalDateTime.of(2026, 12, day, hour, minute, second).atZone(iran).toInstant().toEpochMilli()

    private fun record(text: BankText, atMillis: Long) = MoneyBooks.Record(++ids, 1, "bank", atMillis, text)

    private fun move(
        rials: Long, atMillis: Long, incoming: Boolean = false, kind: BankMovement.Kind = BankMovement.Kind.Purchase,
        balance: Long? = null, bank: Bank = Bank.Saman, account: String = "111-1",
    ) = record(BankMovement(bank, account, incoming, rials, balance, kind), atMillis)

    private fun code(rials: Long, atMillis: Long, payee: String? = null, card: String? = null) =
        record(BankCode(Bank.Saman, "123456", rials, payee, card), atMillis)

    private fun book(vararg records: MoneyBooks.Record, data: MoneyData = MoneyData(), options: MoneyOptions = MoneyOptions()) =
        MoneyBooks.build(records.toList(), data, iran, options)

    private fun filledIn(payee: String?, card: String?, data: MoneyData) =
        MoneyBooks.filledIn(BankMovement(Bank.Saman, "111-1", false, 7_000, null), payee, card, data)?.id

    private fun key(r: MoneyBooks.Record) = MovementKey.of(r.text as BankMovement, r.atMillis).toString()

    private fun marked(r: MoneyBooks.Record, category: String?, payee: String? = null, card: String? = null, updated: Long = 1) =
        key(r) to MoneyMark(key(r), category, payee, card, updatedAtMillis = updated)

    @Test
    fun `keys survive being written and read`() {
        val key = MovementKey("Blu|", false, 5_000, null, 1_700_000_000_000)
        assertEquals(key, MovementKey.parse(key.toString()))
        assertEquals(-3L, MovementKey.parse(key.copy(balance = -3).toString())?.balance)
        assertNull(MovementKey.parse("nonsense"))
    }

    @Test
    fun `months follow the Persian calendar`() {
        assertEquals(azar, MoneyMonth.of(LocalDate.of(2026, 12, 21)))
        assertEquals(MoneyMonth(1405, 10), MoneyMonth.of(LocalDate.of(2026, 12, 22)))
        assertEquals(MoneyMonth(1406, 1), MoneyMonth(1405, 12) + 1)
        assertEquals(MoneyMonth(1404, 12), MoneyMonth(1405, 1) + -1)
        assertEquals(azar, MoneyMonth.parse(azar.toString()))
        assertNull(MoneyMonth.parse("1405-13"))
    }

    @Test
    fun `purchases are spending, other withdrawals wait for a label`() {
        val s = book(
            move(3_000_000, at(1, 12)),
            move(20_000_000, at(1, 13), kind = BankMovement.Kind.Transfer),
            move(9_000_000, at(1, 14), kind = BankMovement.Kind.Other),
            move(100_000, at(1, 15), kind = BankMovement.Kind.Other),
            move(1_000_000, at(1, 16), kind = BankMovement.Kind.Bill),
            options = MoneyOptions(1_000_000, 1_000_000)).summary(azar, business = false)
        assertEquals(4_100_000, s.spent)
        assertEquals(setOf(MoneyGroup.PURCHASES, MoneyGroup.SMALL, "bills"), s.spending.map { it.id }.toSet())
        assertEquals(MoneyGroup(MoneyGroup.UNKNOWN, 29_000_000, 2), s.other.single())
        assertEquals(listOf(20_000_000L, 9_000_000L, 3_000_000L), s.toLabel.map { it.rials })
    }

    @Test
    fun `a transfer labelled as home is spending, one to a person is not`() {
        val rent = move(90_000_000, at(1, 12), kind = BankMovement.Kind.Transfer)
        val friend = move(5_000_000, at(2, 12), kind = BankMovement.Kind.Transfer)
        val s = book(rent, friend, data = MoneyData(mapOf(marked(rent, "home"), marked(friend, "people")))).summary(azar, false)
        assertEquals(90_000_000, s.spent)
        assertEquals("people", s.other.single().id)
        assertTrue(s.toLabel.isEmpty())
    }

    @Test
    fun `deposits are income only under an income label`() {
        val salary = move(400_000_000, at(1, 10), incoming = true, kind = BankMovement.Kind.Other)
        val back = move(2_000_000, at(2, 10), incoming = true, kind = BankMovement.Kind.Other)
        val unknown = move(7_000_000, at(3, 10), incoming = true, kind = BankMovement.Kind.Other)
        val s = book(salary, back, unknown, data = MoneyData(mapOf(marked(salary, "salary"), marked(back, "paid_back")))).summary(azar, false)
        assertEquals(400_000_000, s.income)
        assertEquals(setOf("paid_back", MoneyGroup.DEPOSITS), s.other.map { it.id }.toSet())
    }

    @Test
    fun `routine early deposits are sales`() {
        val daily = (1..5).map { move(10_000_000L + it, at(it, 4, 10 + it), incoming = true, kind = BankMovement.Kind.Other) }
        val noon = move(8_000_000, at(5, 12), incoming = true, kind = BankMovement.Kind.Other)
        val elsewhere = move(8_000_000, at(5, 4, 20), incoming = true, kind = BankMovement.Kind.Other, account = "222-2")
        val book = book(*(daily + noon + elsewhere).toTypedArray())
        assertEquals(5, book.entries.count { it.category?.id == "sales" && it.by == MoneyEntry.By.Text })
        assertEquals(listOf(true, false), book.accounts.map { it.settles })
        assertFalse("only the user says so", book.accounts.any { it.business })
        assertTrue(book(*daily.take(4).toTypedArray()).entries.all { it.category == null })
    }

    @Test
    fun `a label beats what the text says`() {
        val daily = (1..5).map { move(10_000_000L + it, at(it, 4, 10), incoming = true, kind = BankMovement.Kind.Other) }
        val book = book(*daily.toTypedArray(), data = MoneyData(mapOf(marked(daily[0], "paid_back"))))
        assertEquals("paid_back", book.entries.last().category?.id)
        assertEquals(MoneyEntry.By.User, book.entries.last().by)
    }

    @Test
    fun `a shop is remembered, even after its codes are gone`() {
        val first = move(3_000_000, at(1, 12, 1))
        val second = move(4_000_000, at(2, 12, 1))
        val data = MoneyData(mapOf(marked(first, "shopping", payee = "كتاب‌فروشی برگ")))
        val entry = book(first, code(4_000_000, at(2, 12), payee = "کتاب‌فروشی  برگ"), second, data = data).entries.first()
        assertEquals("shopping", entry.category?.id)
        assertEquals(MoneyEntry.By.Remembered, entry.by)
        assertEquals("shopping", filledIn("کتاب‌فروشی برگ", null, data))
        assertNull(filledIn("another", null, data))
    }

    @Test
    fun `the latest label for a card counts`() {
        val a = move(3_000_000, at(1, 12), kind = BankMovement.Kind.Transfer)
        val b = move(4_000_000, at(2, 12), kind = BankMovement.Kind.Transfer)
        val data = MoneyData(mapOf(marked(a, "home", card = "1214", updated = 5), marked(b, "people", card = "1214", updated = 4)))
        assertEquals("home", filledIn(null, "1214", data))
    }

    @Test
    fun `one code belongs to one payment`() {
        val book = book(code(3_000_000, at(1, 12), payee = "Barg"), move(3_000_000, at(1, 12, 1)), move(3_000_000, at(1, 12, 3)))
        assertEquals(listOf(null, "Barg"), book.entries.map { it.payee })
    }

    @Test
    fun `a text sent twice counts once`() {
        val book = book(
            move(3_000_000, at(1, 12), balance = 50_000_000), move(3_000_000, at(1, 12, 1), balance = 50_000_000),
            // Money came back in between: a real second purchase.
            move(3_000_000, at(1, 12, 5), incoming = true, balance = 53_000_000), move(3_000_000, at(1, 12, 9), balance = 50_000_000),
            // No balance to tell them apart by.
            move(1_000, at(1, 13), account = "2"), move(1_000, at(1, 13, 1), account = "2"),
        )
        assertEquals(5, book.entries.size)
    }

    @Test
    fun `moves between own accounts pair up one to one`() {
        val book = book(
            move(5_000_000, at(1, 12), kind = BankMovement.Kind.Transfer),
            move(5_000_000, at(1, 12, 0, 20), incoming = true, bank = Bank.Mellat, account = "9", kind = BankMovement.Kind.Other),
            move(5_000_000, at(1, 12, 0, 40), incoming = true, bank = Bank.Melli, account = "8", kind = BankMovement.Kind.Other),
        )
        assertEquals(2, book.entries.count { it.category?.id == "own" })
        assertEquals(0, book.summary(azar, false).spent)
    }

    @Test
    fun `a balance that doesn't add up is said`() {
        val s = book(
            move(3_000_000, at(1, 12), balance = 50_000_000),
            move(1_000_000, at(2, 12), balance = 48_990_000),
            move(1_000_000, at(3, 12), balance = 47_990_000),
        ).summary(azar, false)
        assertEquals(mapOf("Saman|111-1" to -10_000L), s.unexplained)
    }

    @Test
    fun `business accounts have their own totals`() {
        val shop = move(3_000_000, at(1, 12), account = "222-2")
        val book = book(shop, move(1_000_000, at(1, 13)), data = MoneyData(business = mapOf("Saman|222-2" to true)))
        assertEquals(1_000_000, book.summary(azar, false).spent)
        assertEquals(3_000_000, book.summary(azar, true).spent)
    }

    @Test
    fun `suggestions follow amount and hour, then the kind`() {
        val none = MoneyData()
        fun ids(m: BankMovement, millis: Long, data: MoneyData) = MoneyBooks.suggest(m, millis, data).map { it.id }
        val lunch = BankMovement(Bank.Saman, "111-1", false, 3_000_000, null, BankMovement.Kind.Purchase)
        assertEquals(listOf("groceries", "eating_out", "shopping"), ids(lunch, at(9, 13), none))
        assertEquals("people", ids(lunch.copy(kind = BankMovement.Kind.Transfer), at(9, 13), none).first())
        val past = (1..3).map { move(2_800_000, at(it, 13)) }.map { marked(it, "health") } +
            (4..8).map { move(90_000_000, at(it, 13)) }.map { marked(it, "home") }
        assertEquals(listOf("health", "groceries", "eating_out"), ids(lunch, at(9, 13), MoneyData(past.toMap())))
        assertTrue(ids(lunch.copy(incoming = true), at(9, 13), MoneyData(past.toMap())).none { it == "health" })
    }

    @Test
    fun `a label for a category that is gone is no label`() {
        val m = move(3_000_000, at(1, 12))
        val gym = MoneyCategory("c-1", MoneyCategory.Side.Out, name = "Gym")
        assertEquals(gym, book(m, data = MoneyData(mapOf(marked(m, "c-1")), custom = listOf(gym))).entries.single().category)
        assertNull(book(m, data = MoneyData(mapOf(marked(m, "c-1")))).entries.single().category)
    }

    @Test
    fun `a split payment counts in each of its categories`() {
        val m = move(10_000_000, at(1, 12))
        fun split(vararg parts: MoneyPart) = book(m, data = MoneyData(mapOf(key(m) to MoneyMark(key(m), "shopping", parts = parts.toList()))))
        val book = split(MoneyPart("shopping", 7_000_000), MoneyPart("people", 3_000_000))
        val s = book.summary(azar, false)
        assertEquals(7_000_000, s.spent)
        assertEquals(MoneyGroup("people", 3_000_000, 1), s.other.single())
        assertEquals(3_000_000L, book.shares(azar, false, "people").single().rials)
        assertEquals("shares that don't add up are dropped", 10_000_000, split(MoneyPart("shopping", 7_000_000), MoneyPart("people", 1)).summary(azar, false).spent)
    }

    @Test
    fun `a contact's rule labels its shop and cards, or keeps asking`() {
        val card = "621986******4410"
        fun data(category: String) = MoneyData(
            rules = listOf(
                MoneyRule(MoneyRule.Kind.Contact, "shopco", category),
                MoneyRule(MoneyRule.Kind.Payee, MoneyRule.shopKey("برگ بوک"), contact = "shopco"),
                MoneyRule(MoneyRule.Kind.Payee, MoneyRule.cardKey(card), contact = "shopco"),
            ),
        )
        assertEquals("fun", filledIn("برگ‌بوک", null, data("fun")))
        assertEquals("fun", filledIn(null, "4410", data("fun")))
        assertNull(filledIn(null, "603799******4410", data("fun")))
        val paid = move(3_000_000, at(1, 12, 1))
        val labelled = data(MoneyRule.ASK).copy(marks = mapOf(marked(paid, "home", payee = "برگ بوک")))
        assertNull(filledIn("برگ بوک", null, labelled))
        val book = book(code(3_000_000, at(1, 12), payee = "برگ‌بوک"), paid, data = data("fun"))
        assertEquals(MoneyEntry.By.Rule, book.entries.single().by)
        assertEquals(1, book.paidTo("shopco", data("fun")).size)
    }

    @Test
    fun `an amount's rule is for one account only`() {
        val rent = move(90_000_000, at(1, 12), kind = BankMovement.Kind.Other)
        val other = move(90_000_000, at(1, 13), kind = BankMovement.Kind.Other, account = "2")
        val data = MoneyData(rules = listOf(MoneyRule(MoneyRule.Kind.Amount, MoneyRule.amountKey("Saman|111-1", false, 90_000_000), "home")))
        assertEquals(listOf(null, "home"), book(rent, other, data = data).entries.map { it.category?.id })
    }

    @Test
    fun `one payment can be a business's, and an account can count nowhere`() {
        val a = move(3_000_000, at(1, 12))
        val hidden = move(9_000_000, at(1, 13), account = "2")
        val book = book(a, hidden, data = MoneyData(mapOf(key(a) to MoneyMark(key(a), business = true)), leftOut = setOf("Saman|2")))
        assertEquals(3_000_000, book.summary(azar, true).spent)
        assertEquals(0, book.summary(azar, false).spent)
        assertTrue(book.hasBusiness)
    }

    @Test
    fun `a month can start on payday`() {
        assertEquals(MoneyMonth(1405, 8), MoneyMonth.of(LocalDate.of(2026, 12, 15), start = 25))
        assertEquals(azar, MoneyMonth.of(LocalDate.of(2026, 12, 16), start = 25))
        assertEquals(LocalDate.of(2026, 12, 16), azar.firstDay(25))
        assertEquals(30, azar.length())
        val book = book(move(1_000_000, at(16, 9)), move(2_000_000, at(17, 9)), options = MoneyOptions(monthStart = 25))
        assertEquals(listOf(1_000_000L, 3_000_000L, 3_000_000L), book.spentByDay(azar, false).take(3))
    }

    @Test
    fun `sent to people counts when the user wants it, and settlements are sales only then too`() {
        val friend = move(5_000_000, at(2, 12), kind = BankMovement.Kind.Transfer)
        val data = MoneyData(mapOf(marked(friend, "people")))
        assertEquals(5_000_000, book(friend, data = data, options = MoneyOptions(countPeople = true)).summary(azar, false).spent)
        val daily = (1..5).map { move(10_000_000L + it, at(it, 4, 10), incoming = true, kind = BankMovement.Kind.Other) }
        assertTrue(book(*daily.toTypedArray(), options = MoneyOptions(autoSales = false)).entries.all { it.category == null })
    }

    @Test
    fun `a payment about the same day each month is regular`() {
        val day = 86_400_000L
        val rent = (0..2).map { move(90_000_000, at(3, 12) - it * 30 * day, kind = BankMovement.Kind.Transfer) }
        val often = (0..5).map { move(4_000_000, at(4, 12) - it * 15 * day) }
        val book = book(*(rent + often).toTypedArray())
        assertEquals(listOf(90_000_000L), book.regular(azar, false).map { it.last.rials })
        assertTrue(book(*rent.take(2).toTypedArray()).regular(azar, false).isEmpty())
    }

    @Test
    fun `a month the texts begin in is compared with nothing`() {
        val day = 86_400_000L
        val book = book(move(1_000, at(1, 12)), move(1_000, at(1, 12) - 30 * day), move(1_000, at(1, 12) - 60 * day), move(1_000, at(1, 12) - 90 * day))
        assertFalse(book.isWhole(azar + -3))
        assertTrue(book.isWhole(azar + -2))
        assertEquals(1_000L, book.usual(azar, false))
        assertNull(book.usual(azar + -1, false))
    }

    @Test
    fun `categories are the user's to rename, hide and order`() {
        val data = MoneyData(looks = mapOf("fun" to MoneyLook("fun", name = "Games", position = 0, limitRials = 5), "health" to MoneyLook("health", hidden = true)))
        assertEquals("Games", data.categories.first { it.id == "fun" }.name)
        val offered = MoneyBooks.offered(false, data).map { it.id }
        assertTrue(offered.indexOf("fun") < 2)
        assertFalse("health" in offered)
    }

    @Test
    fun `a card is written with every digit the text shows`() {
        assertEquals("6219 86•• •••• 4410", BankCard.written(BankCard.of("621986", "4410")))
        assertEquals("•• 4410", BankCard.written("4410"))
    }

    @Test
    fun `card to card is a transfer`() {
        val text = BankTexts.read("bank maskan", "کارت به کارت: -5,000,000\nحساب: 123456\nمانده: 10,000,000") as BankMovement
        assertEquals(BankMovement.Kind.Transfer, text.kind)
    }
}
