package com.essage.app.bank

import android.Manifest
import android.app.Application
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.essage.app.EssageApp
import com.essage.app.otp.OtpOverlay
import com.essage.app.otp.PopupContent
import com.essage.app.receiver.IncomingBoost
import com.essage.app.settings.AppSettings
import com.essage.app.settings.BankMinimum
import com.essage.core.telephony.IncomingSms
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowSettings
import java.time.Duration
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

/** Bank texts from arrival to popup and notification. Every text, shop, account and amount is made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@LooperMode(LooperMode.Mode.PAUSED)
class BankAlertTest {
    private val app: EssageApp get() = ApplicationProvider.getApplicationContext()
    private val manager get() = app.getSystemService(NotificationManager::class.java)
    private val keyguard get() = shadowOf(app.getSystemService(KeyguardManager::class.java))
    private val store = FakeSmsStore()
    private val before = AppSettings()
    private var clock = 1_700_000_000_000L
    private var nextId = 1L

    @Before
    fun setUp() {
        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_SMS)
        ShadowSettings.setCanDrawOverlays(true)
        OtpOverlay.drawnForTest = true
        ShadowContentResolver.registerProviderInternal("sms", Robolectric.buildContentProvider(FakeSmsStore::class.java).get().also { it.rows = store.rows })
        app.settings.update { before }
        app.getSharedPreferences("overnight_deposits", 0).edit().clear().commit()
    }

    @After
    fun tearDown() {
        OtpOverlay.dismiss()
        OtpOverlay.drawnForTest = null
        IncomingBoost.releaseAllForTest()
        app.settings.update { before }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun <T> offMain(block: suspend () -> T): T {
        val done = AtomicReference<Result<T>?>(null)
        Thread { done.set(runCatching { runBlocking { block() } }) }.start()
        val deadline = System.currentTimeMillis() + 20_000
        while (done.get() == null) {
            check(System.currentTimeMillis() < deadline) { "didn't finish" }
            // Only what is due: a frame-driven card would race to its end otherwise.
            shadowOf(Looper.getMainLooper()).runOneTask()
            Thread.sleep(2)
        }
        return done.get()!!.getOrThrow()
    }

    /** Stores the text like the receiver does, then handles it. */
    private fun arrives(from: String, body: String, afterMillis: Long = 5_000): IncomingSms {
        clock += afterMillis
        val sms = IncomingSms(nextId++, threadId = from.hashCode().toLong() and 0xFFFF, address = from, body = body, dateMillis = clock, subscriptionId = 1)
        store.rows += Row(sms.messageId, sms.threadId, from, body, clock)
        offMain { app.incomingHandler.handle(sms) }
        return sms
    }

    private val card: MoneyCard? get() = (OtpOverlay.content as? PopupContent.Money)?.card
    private val code: PopupContent.Code? get() = OtpOverlay.content as? PopupContent.Code
    private fun threadPosts(): List<Notification> = shadowOf(manager).allNotifications.filter { it.channelId != "codes" }
    private fun alerts(n: Notification) = n.group == null || n.groupAlertBehavior != Notification.GROUP_ALERT_SUMMARY

    private fun samanCode(rials: String) = "بانک سامان\nخرید\nکتاب‌فروشی برگ\nمبلغ $rials ریال\nرمز 482913"
    private fun samanOut(rials: String, balance: String) = "بانک سامان\nبرداشت مبلغ $rials خرید\nاز 111-222-333333-1\nمانده $balance\n1405/1/2\n10:20"
    private fun samanIn(rials: String, balance: String) = "بانک سامان\nواریز مبلغ $rials\nبه 111-222-333333-1\nمانده $balance\n1405/1/2\n10:20"
    private fun mellatIn(rials: String, balance: String) = "حساب1234567890\nواریز$rials\nمانده$balance\n05/01/02-10:20"
    private fun mellatOut(rials: String, balance: String) = "حساب1234567890\nبرداشت$rials\nمانده$balance\n05/01/02-10:20"

    @Test
    fun aWithdrawalPopsUpAndItsNotificationWaitsSilently() {
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        val movement = card as MoneyCard.Movement
        assertEquals(12_400_000L, movement.rials)
        assertEquals(186_000_000L, movement.before)
        assertEquals("Saman Bank", movement.bank.name)
        assertFalse(alerts(threadPosts().single()))
    }

    @Test
    fun switchedOffItIsAnOrdinaryText() {
        app.settings.update { it.copy(bankCards = false) }
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        assertFalse(OtpOverlay.isShowing)
        assertTrue(alerts(threadPosts().single()))
        assertEquals("nothing is held back on the lock screen", Notification.VISIBILITY_PRIVATE, threadPosts().single().visibility)
        assertNull(threadPosts().single().publicVersion)
    }

    @Test
    fun switchedOffACodeHasNoPaymentOnIt() {
        app.settings.update { it.copy(bankCards = false) }
        arrives(SAMAN, samanCode("12,400,000"))
        assertEquals("482913", code?.code)
        assertNull(code?.payment)
    }

    @Test
    fun aLookAlikeSenderGetsNoCard() {
        arrives("SamanBank", samanOut("12,400,000", "173,600,000"))
        assertFalse(OtpOverlay.isShowing)
        assertTrue(alerts(threadPosts().single()))
    }

    @Test
    fun aCodeSaysWhatItPaysForAndTurnsIntoItsReceipt() {
        arrives(SAMAN, samanCode("12,400,000"))
        assertEquals("کتاب‌فروشی برگ", code?.payment?.payee)
        assertEquals(12_400_000L, code?.payment?.rials)
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        val movement = card as MoneyCard.Movement
        assertEquals("کتاب‌فروشی برگ", movement.payee)
        assertTrue("the spent code's notification is gone", shadowOf(manager).allNotifications.none { it.channelId == "codes" })
    }

    @Test
    fun anotherPaymentNeverTakesACodeAway() {
        arrives(SAMAN, samanCode("12,400,000"))
        arrives(SAMAN, samanOut("900,000", "173,600,000"))
        assertEquals("482913", code?.code)
        assertTrue("so its notification alerts", alerts(threadPosts().single()))
    }

    @Test
    fun theMinimumHoldsBackSmallWithdrawalsOnly() {
        app.settings.update { it.copy(bankMinimum = BankMinimum.OneMillion) }
        arrives(SAMAN, samanOut("900,000", "100,000,000"))
        assertFalse(OtpOverlay.isShowing)
        assertTrue(alerts(threadPosts().single()))
        arrives(SAMAN, samanIn("900,000", "100,900,000"))
        assertTrue("deposits always do", (card as MoneyCard.Movement).incoming)
    }

    @Test
    fun theMinimumDoesNotHoldBackTheReceiptOfACodeOnScreen() {
        app.settings.update { it.copy(bankMinimum = BankMinimum.OneMillion) }
        arrives(SAMAN, samanCode("900,000"))
        arrives(SAMAN, samanOut("900,000", "100,000,000"))
        assertNotNull(card)
    }

    @Test
    fun twoBanksTellingOfOneMoveGiveOneCard() {
        arrives(SAMAN, samanOut("50,000,000", "123,600,000"))
        arrives(MELLAT, mellatIn("50,000,000", "91,000,000"))
        val moved = card as MoneyCard.Moved
        assertEquals("Saman Bank" to "Bank Mellat", moved.from.name to moved.to.name)
        assertEquals(123_600_000L to 91_000_000L, moved.fromAfter to moved.toAfter)
        assertEquals(setOf(1L, 2L), moved.messageIds)
    }

    @Test
    fun theDepositOfAMoveMayComeFirst() {
        arrives(MELLAT, mellatIn("50,000,000", "91,000,000"))
        arrives(SAMAN, samanOut("50,000,000", "123,600,000"))
        assertEquals("Saman Bank", (card as MoneyCard.Moved).from.name)
    }

    @Test
    fun anotherMovementWaitsForTheCardOnScreen() {
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        arrives(MELLAT, mellatOut("3,000,000", "70,000,000"))
        assertEquals(12_400_000L, card?.let { (it as MoneyCard.Movement).rials })
        // The first one leaves by itself; whether or not the second is still up, both had their turn.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(70))
        assertFalse(OtpOverlay.isShowing)
        assertFalse(IncomingBoost.active)
    }

    @Test
    fun aHiddenPopupMakesTheNotificationAlertOnceWithOneLine() {
        OtpOverlay.drawnForTest = false
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertFalse(OtpOverlay.isShowing)
        val post = threadPosts().single()
        assertTrue(alerts(post))
        val style = androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(post)
        assertEquals(1, style?.messages?.size)
    }

    @Test
    fun onTheLockScreenTheAmountIsHiddenAndTheNotificationAlerts() {
        keyguard.setKeyguardLocked(true)
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        assertFalse(OtpOverlay.isShowing)
        val public = threadPosts().single().publicVersion
        assertNotNull(public)
        assertFalse("12,400,000" in public.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertTrue("a withdrawal is never silent, day or night", alerts(threadPosts().single()))
    }

    @Test
    fun nightEndsAtSeven() {
        fun at(hour: Int) = hour * 3_600_000L
        assertTrue(OvernightDeposits.isNight(at(0), ZoneOffset.UTC))
        assertTrue(OvernightDeposits.isNight(at(7) - 1, ZoneOffset.UTC))
        assertFalse(OvernightDeposits.isNight(at(7), ZoneOffset.UTC))
        assertFalse(OvernightDeposits.isNight(at(23), ZoneOffset.UTC))
    }

    private fun stored(from: String, body: String, read: Boolean = false, at: Long): Long {
        val id = nextId++
        store.rows += Row(id, 9, from, body, at, read)
        return id
    }

    @Test
    fun theNightsDepositsShowTogetherAtTheUnlock() {
        val now = System.currentTimeMillis()
        val ids = listOf(
            stored(SAMAN, samanIn("30,000,000", "130,000,000"), at = now - 3 * HOUR),
            stored(SAMAN, samanIn("50,000,000", "180,000,000"), at = now - 2 * HOUR),
            stored(MELLAT, mellatIn("4,500,000", "30,000,000"), at = now - HOUR),
            stored(SAMAN, samanIn("70,000,000", "250,000,000"), read = true, at = now - HOUR),
        )
        keyguard.setKeyguardLocked(true)
        ids.forEach { OvernightDeposits.add(app, it, now - 3 * HOUR) }
        assertFalse(offMain { OvernightDeposits.check(app) })
        assertFalse("still locked", OtpOverlay.isShowing)
        assertTrue(OvernightDeposits.hasPending(app))

        keyguard.setKeyguardLocked(false)
        var seen: MoneyCard? = null
        val watcher = Thread { while (seen == null && !Thread.interrupted()) { seen = card; Thread.sleep(1) } }.apply { start() }
        assertTrue(offMain { OvernightDeposits.check(app) })
        watcher.interrupt()
        val night = seen as MoneyCard.Overnight
        assertEquals("the one already read is left out", 3, night.count)
        assertEquals(84_500_000L, night.rials)
        val saman = night.accounts.first()
        assertEquals(100_000_000L to 180_000_000L, saman.before to saman.after)
        assertFalse(OvernightDeposits.hasPending(app))
    }

    /** What the unlock shows for [ids], paid while the phone was locked. */
    private fun afterUnlock(ids: List<Long>, now: Long): MoneyCard? {
        ids.forEach { OvernightDeposits.addPayment(app, it, now - 3 * HOUR) }
        var seen: MoneyCard? = null
        val watcher = Thread { while (seen == null && !Thread.interrupted()) { seen = card; Thread.sleep(1) } }.apply { start() }
        assertTrue(offMain { OvernightDeposits.check(app) })
        watcher.interrupt()
        assertFalse(OvernightDeposits.hasPending(app))
        return seen
    }

    @Test
    fun aPaymentCardAsksWhatItWasFor() {
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        val ask = (card as MoneyCard.Movement).ask
        assertEquals(3, ask?.suggested?.size)
        assertNull(ask?.chosen)
    }

    @Test
    fun aSmallPaymentCardAsksNothing() {
        arrives(SAMAN, samanOut("900,000", "173,600,000"))
        assertNull((card as MoneyCard.Movement).ask)
    }

    /** Asking on the card can be turned off alone; the payment then waits in the review. */
    @Test
    fun askingOnTheCardAndAtTheUnlockTurnOffEachAlone() {
        app.settings.update { it.copy(moneyAskOnCard = false) }
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        assertNull((card as MoneyCard.Movement).ask)
        OtpOverlay.dismiss()
        app.settings.update { it.copy(moneyAskOnCard = true, moneyAskAtUnlock = false) }
        keyguard.setKeyguardLocked(true)
        arrives(SAMAN, samanOut("22,400,000", "151,200,000"))
        assertFalse(OvernightDeposits.hasPending(app))
    }

    /** With Financials off, bank cards are exactly what they were before it came. */
    @Test
    fun withMoneyOffCardsAskNothingAndLeaveAsBefore() {
        app.settings.update { it.copy(money = false) }
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        assertNull((card as MoneyCard.Movement).ask)
        OtpOverlay.dismiss()
        keyguard.setKeyguardLocked(true)
        arrives(SAMAN, samanOut("22,400,000", "151,200,000"))
        assertFalse("nothing waits for the unlock", OvernightDeposits.hasPending(app))
        assertTrue(alerts(threadPosts().last()))
    }

    @Test
    fun aPaymentOnALockedPhoneAlertsAndWaitsToBeAsked() {
        keyguard.setKeyguardLocked(true)
        arrives(SAMAN, samanOut("12,400,000", "173,600,000"))
        assertTrue(alerts(threadPosts().single()))
        assertTrue(OvernightDeposits.hasPending(app))
    }

    @Test
    fun onePaymentMissedIsAskedAtTheUnlock() {
        val now = System.currentTimeMillis()
        val seen = afterUnlock(listOf(stored(SAMAN, samanOut("12,400,000", "173,600,000"), at = now - HOUR)), now)
        assertNotNull((seen as MoneyCard.Movement).ask)
    }

    @Test
    fun severalMissedPaymentsLeadToTheList() {
        val now = System.currentTimeMillis()
        val seen = afterUnlock(
            listOf(
                stored(SAMAN, samanOut("12,400,000", "173,600,000"), at = now - 2 * HOUR),
                stored(MELLAT, mellatOut("8,000,000", "40,000,000"), at = now - HOUR),
                stored(MELLAT, mellatOut("9,000,000", "31,000,000"), read = true, at = now - HOUR + 5),
                stored(MELLAT, mellatOut("100,000", "30,900,000"), at = now - HOUR + 9),
            ),
            now,
        ) as MoneyCard.Missed
        assertEquals("not the one read already, nor the small one", 2, seen.count)
        assertEquals(20_400_000L, seen.rials)
    }

    @Test
    fun depositsOlderThanADayAreDropped() {
        val now = System.currentTimeMillis()
        val id = stored(SAMAN, samanIn("30,000,000", "130,000,000"), at = now - 30 * HOUR)
        OvernightDeposits.add(app, id, now - 30 * HOUR)
        assertTrue(offMain { OvernightDeposits.check(app) })
        assertFalse(OtpOverlay.isShowing)
        assertFalse(OvernightDeposits.hasPending(app))
    }

    private companion object {
        const val SAMAN = "+989999920000"
        const val MELLAT = "Bank Mellat"
        const val HOUR = 3_600_000L
    }
}

data class Row(val id: Long, val threadId: Long, val address: String, val body: String, val date: Long, val read: Boolean = false)

/** Just enough of Android's message store for the last texts. */
class FakeSmsStore : ContentProvider() {
    var rows: MutableList<Row> = java.util.Collections.synchronizedList(mutableListOf())

    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val columns = projection ?: arrayOf("_id")
        val cursor = MatrixCursor(columns)
        // The one query under test: received, before args[1], after args[2].
        if (args?.size != 5) return cursor
        rows.toList().filter { it.date < args[1].toLong() && it.date > args[2].toLong() }.sortedBy { it.date }.forEach { row ->
            cursor.addRow(
                columns.map {
                    when (it) {
                        "_id" -> row.id
                        "thread_id" -> row.threadId
                        "address" -> row.address
                        "body" -> row.body
                        "date" -> row.date
                        "type" -> 1
                        "read" -> if (row.read) 1 else 0
                        else -> null
                    }
                },
            )
        }
        return cursor
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
