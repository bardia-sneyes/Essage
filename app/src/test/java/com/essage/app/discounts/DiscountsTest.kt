package com.essage.app.discounts

import android.app.Application
import android.content.Context
import com.essage.app.brands.ListedBrand
import com.essage.core.telephony.Brand
import com.essage.core.telephony.Conversation
import com.essage.core.telephony.Direction
import com.essage.core.telephony.Message
import com.essage.core.telephony.MessageStatus
import com.essage.core.telephony.MessagesRepository
import com.essage.core.telephony.Recipient
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Made-up texts, shops and codes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class DiscountsTest {
    private val today: LocalDate = LocalDate.of(2026, 12, 9)
    private var now = at(today)
    private val texts = ArrayList<Message>()
    private val blocked = HashSet<String>()
    private var reads = 0

    private fun at(day: LocalDate, hour: Int = 12) = LocalDateTime.of(day.year, day.month, day.dayOfMonth, hour, 0).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun text(body: String, daysAgo: Long = 0, from: String = "+98700012", id: Long = texts.size + 1L) =
        Message(id, 9, from, body, at(today.minusDays(daysAgo)), Direction.Incoming, MessageStatus.Received, true, false, -1).also(texts::add)

    /** Only what [Discounts] asks for. */
    private val repository = object : MessagesRepository by unused() {
        override fun conversations(): Flow<List<Conversation>> = flowOf(emptyList())
        override suspend fun recipient(address: String) = Recipient(address, null, null)
        override suspend fun incomingSmsBefore(beforeMillis: Long, limit: Int, afterMillis: Long, afterId: Long): List<Message> {
            reads++
            return texts.sortedWith(compareBy({ it.dateMillis }, { it.id }))
                .filter { it.dateMillis < beforeMillis && (it.dateMillis > afterMillis || it.dateMillis == afterMillis && it.id > afterId) }
                .take(limit)
        }
    }

    private fun unused() = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(MessagesRepository::class.java)) { _, m, _ -> error("Not expected: ${m.name}") } as MessagesRepository

    private val names = object : ShopNames {
        override fun listed() = emptyList<ListedBrand>()
        override fun shown(brand: ListedBrand) = Brand(brand.id, brand.en, 0, 0, null)
        override val revision = flowOf(0)
    }

    private fun discounts(canRead: Boolean = true) = Discounts(
        repository = repository,
        names = names,
        isBlocked = { it in blocked },
        codeRule = { null },
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences("discounts", Context.MODE_PRIVATE),
        canRead = { canRead },
        now = { now },
        zone = { ZoneOffset.UTC },
    )

    private fun List<ShopDiscounts>.codes() = map { s -> s.shop.name to s.offers.map { it.discount.code } }
    private fun load(d: Discounts = discounts()) = runBlocking { d.load() }

    @Test
    fun `groups by shop, soonest end first`() {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20\nتا ۳۰ آذر")
        text("کباب نارنج\n۱۰۰ هزار تومان تخفیف\nکد: KABAB1")
        text("کباب نارنج🍽\n۵۰ هزار تومان تخفیف\nکد: KABAB2\nتا فردا", from = "+98700013")
        assertEquals(listOf("کباب نارنج" to listOf("KABAB2", "KABAB1"), "کافه بهار" to listOf("BAHAR20")), load().codes())
    }

    @Test
    fun `ended codes go, and undated ones after a month`() {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: OLD20\nتا ۱۵ آذر", daysAgo = 8)
        text("کافه بهار\n۲۰٪ تخفیف\nکد: LAST20\nتا ۱۸ آذر", daysAgo = 5)
        text("کباب نارنج\n۲۰٪ تخفیف\nکد: MONTH30", daysAgo = 30)
        text("کباب نارنج\n۲۰٪ تخفیف\nکد: MONTH31", daysAgo = 31)
        assertEquals(listOf("LAST20", "MONTH30"), load().flatMap { s -> s.offers.map { it.discount.code } })
    }

    @Test
    fun `the same code sent again is one offer that follows the newest text`() {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20\nتا ۳۰ آذر", daysAgo = 4)
        val reminder = text("کافه بهار\nیادت نره! ۲۵٪ تخفیف\nکد: bahar20")
        val offer = load().single().offers.single()
        assertEquals(25, offer.discount.percent)
        assertEquals(LocalDate.of(2026, 12, 21), offer.discount.ends)
        assertEquals("sms-${reminder.id}", offer.messageKey)
    }

    @Test
    fun `a used code stays away until it is good for longer`() {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20\nتا ۲۰ آذر", daysAgo = 1)
        val discounts = discounts()
        val offer = load(discounts).single().offers.single()
        discounts.markUsed(offer)
        assertTrue(load(discounts).isEmpty())
        text("کافه بهار\nیادت نره! ۲۰٪ تخفیف\nکد: BAHAR20\nتا ۲۰ آذر")
        assertTrue("A reminder brings nothing back", load(discounts()).isEmpty())
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20\nتا ۳۰ آذر")
        assertEquals(1, load(discounts).size)
    }

    @Test
    fun `undo brings a used code back`() {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20")
        val discounts = discounts()
        val offer = load(discounts).single().offers.single()
        discounts.markUsed(offer)
        discounts.undoUsed(offer)
        assertEquals(listOf(offer), load(discounts).single().offers)
    }

    @Test
    fun `a deleted text takes its code along`() {
        val text = text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20")
        val discounts = discounts()
        assertEquals(1, load(discounts).size)
        texts.remove(text)
        assertTrue(load(discounts).isEmpty())
    }

    @Test
    fun `blocked senders and login codes are left out`() {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20", from = "+98700099")
        text("کد تایید شما: 482913", from = "Example")
        blocked += "+98700099"
        assertTrue(load().isEmpty())
    }

    @Test
    fun `reads past the first page`() {
        repeat(700) { text("کد تخفیف ندارد", daysAgo = 3) }
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20")
        assertEquals(1, load().size)
        assertEquals(2, reads)
    }

    @Test
    fun `counts the codes, starting from what was known last`() = runBlocking {
        val changes = MutableSharedFlow<Unit>(replay = 1).apply { tryEmit(Unit) }
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20")
        val grill = text("کباب نارنج\n۱۰۰ هزار تومان تخفیف\nکد: KABAB1")
        assertEquals("None known yet, then two found", listOf(0, 2), discounts().count(changes, 0).take(2).toList())
        assertEquals("A new start knows at once", 2, discounts().count(emptyFlow<Unit>()).first())
        texts.remove(grill)
        assertEquals("Gone with its text", listOf(2, 1), discounts().count(changes, 0).take(2).toList())
        val discounts = discounts()
        discounts.markUsed(load(discounts).single().offers.single())
        assertEquals("Used ones don't count", listOf(1, 0), discounts.count(changes, 0).take(2).toList())
        assertEquals(0, discounts().count(emptyFlow<Unit>()).first())
    }

    @Test
    fun `counts none while texts can't be read`() = runBlocking {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20")
        load()
        assertEquals(listOf(0), discounts(canRead = false).count(flowOf(Unit), 0).toList())
    }

    @Test
    fun `shows nothing while texts can't be read`() = runBlocking {
        text("کافه بهار\n۲۰٪ تخفیف\nکد: BAHAR20")
        assertTrue(discounts(canRead = false).shops.first().isEmpty())
        assertEquals(1, discounts().shops.first().size)
    }
}
