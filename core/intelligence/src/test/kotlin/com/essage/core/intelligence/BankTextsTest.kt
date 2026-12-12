package com.essage.core.intelligence

import com.essage.core.intelligence.BankLinks.Dated
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Every bank layout Essage reads, with made-up accounts, shops and amounts. */
class BankTextsTest {
    private val saman = "+989999920000"

    @Test
    fun samanPurchase() {
        val text = "بانک سامان\nبرداشت مبلغ 1,250,000 خریدکالا\nاز ‪111-800-1234567-1‬\nمانده 48,750,000\n1405/9/14\n19:14:09"
        val move = BankMovement(Bank.Saman, "111-800-1234567-1", false, 1_250_000, 48_750_000, BankMovement.Kind.Purchase)
        assertEquals(move, BankTexts.read(saman, text))
        assertEquals(50_000_000L, move.balanceBefore)
    }

    @Test
    fun samanDepositFeeAndTransferWithADescription() {
        assertEquals(
            BankMovement(Bank.Saman, "222-888-1234567-1", true, 5_000_000, 30_000_000),
            BankTexts.read(saman, "بانک سامان\nواریز مبلغ  5,000,000ریال\nبه ‪222-888-1234567-1‬\nمانده 30,000,000\n1405/9/16\n4:16"),
        )
        assertEquals(
            BankMovement.Kind.Fee,
            (BankTexts.read(saman, "بانک سامان\nبرداشت مبلغ 100,000 بابت کارمزد\nاز ‪111-800-1234567-1‬\nمانده 1,000,000\n1405/9/8\n15:38:36") as BankMovement).kind,
        )
        assertEquals(
            BankMovement.Kind.Transfer,
            (BankTexts.read(saman, "بانک سامان\nبرداشت مبلغ 9,000,000 ریال\nاز ‪111-800-1234567-1‬\nمانده 1,000,000\n1405/9/8\n15:38:36\nشرح انتقال وجه آنی به شبا") as BankMovement).kind,
        )
    }

    @Test
    fun samanCodes() {
        val shop = BankTexts.read(saman, "بانک سامان\nخرید\nکتاب‌فروشی نمونه\nمبلغ 12,400,000 ریال\nرمز 671935\nزمان اعتبار رمز 19:11:32")
        assertEquals(BankCode(Bank.Saman, "671935", 12_400_000, payee = "کتاب‌فروشی نمونه", expiresAtSecond = 69_092), shop)
        val card = BankTexts.read(saman, "بانک سامان\n انتقال به\n‪603799*4321‬ \nمبلغ 3,200,000 ریال\nرمز 518204\nزمان اعتبار رمز 10:16:43")
        assertEquals(BankCode(Bank.Saman, "518204", 3_200_000, card = "4321", expiresAtSecond = 37_003), card)
        val transfer = BankTexts.read(saman, "بانک سامان \nانتقال وجه عادی\nمبلغ 450,000,000 ریال\nرمز 902317\nزمان اعتبار رمز 10:57:46")
        assertEquals(BankCode(Bank.Saman, "902317", 450_000_000, expiresAtSecond = 39_466), transfer)
    }

    @Test
    fun mellat() {
        assertEquals(
            BankMovement(Bank.Mellat, "1234567890", false, 12_000_000, 152_000_000),
            BankTexts.read("Bank Mellat", "حساب1234567890\nبرداشت12,000,000\nمانده152,000,000\n05/09/16-22:50"),
        )
        assertEquals(
            BankMovement(Bank.Mellat, "1234567890", true, 8_100, null, BankMovement.Kind.Interest),
            BankTexts.read("Bank Mellat", "واریز سود کوتاه مدت\nحساب1234567890\nمبلغ8,100\n05/09/01"),
        )
        assertEquals(
            BankCode(Bank.Mellat, "48213", 9_900_000, payee = "فروشگاه نمونه"),
            BankTexts.read("Bank Mellat", "محرمانه!\nخرید از\nفروشگاه نمونه \nمبلغ 9,900,000\nرمز پویا 48213"),
        )
    }

    @Test
    fun pasargad() {
        assertEquals(
            BankMovement(Bank.Pasargad, "111.8000.1234567.1", false, 17_800_000, 548_000_000),
            BankTexts.read("B.Pasargad", "111.8000.1234567.1\n-17,800,000 \n09/05_18:39\nمانده: 548,000,000"),
        )
        assertEquals(
            BankMovement(Bank.Pasargad, "111.8000.1234567.1", true, 2_250_000, 550_000_000, BankMovement.Kind.Interest),
            BankTexts.read("B.Pasargad", "*بانک پاسارگاد*\nستاد\nواریز سود به: 111.8000.1234567.1\nمبلغ: 2,250,000 ریال\n05/08/27_02:23\nموجودی: 550,000,000 ریال"),
        )
        // The time in this one is when it was sent, not when the code ends.
        assertEquals(
            BankCode(Bank.Pasargad, "48213", 12_000_000, payee = "فروشگاه نمونه"),
            BankTexts.read("+9820009000", "پاسارگاد\nخرید\nفروشگاه نمونه\nمبلغ: 12,000,000\nرمز:  48213\n02:40:39"),
        )
    }

    @Test
    fun melliAndSepah() {
        assertEquals(
            BankMovement(Bank.Melli, "12345", true, 1_090_000, 307_000_000, BankMovement.Kind.Interest),
            BankTexts.read("+98700717", "بانک ملی ایران\nسود:1,090,000+\nحساب:12345\nمانده:307,000,000\n0909-24:00"),
        )
        assertEquals(
            BankMovement(Bank.Sepah, "1234567890123", true, 8_200, 1_900_000, BankMovement.Kind.Interest),
            BankTexts.read("SEPAH BANK", "بانک سپه\nواریز سود به: 1234567890123\nمبلغ: 8,200ریال\nزمان: 1405/5/10-2:37\nمانده: 1,900,000ریال"),
        )
        assertEquals(
            BankMovement(Bank.Sepah, "1234567890123", false, 600_000, 1_300_000, BankMovement.Kind.Fee),
            BankTexts.read("SEPAH BANK", "بانک سپه\nبرداشت:600,000\nحساب :‪1234567890123‬\nمانده:1,300,000\n7/8-15:35\nبرداشت کارمزد سرویس پیامک"),
        )
    }

    @Test
    fun persianDigitsReadTheSame() {
        assertEquals(
            BankMovement(Bank.Mellat, "1234567890", true, 12_000_000, 152_000_000),
            BankTexts.read("Bank Mellat", "حساب۱۲۳۴۵۶۷۸۹۰\nواریز۱۲,۰۰۰,۰۰۰\nمانده۱۵۲,۰۰۰,۰۰۰\n05/09/16-22:50"),
        )
    }

    @Test
    fun onlyTheBanksOwnSendersCount() {
        val text = "حساب1234567890\nبرداشت12,000,000\nمانده152,000,000\n05/09/16-22:50"
        for (fake in listOf("+989121230001", "Bank Mellatt", "BankMellat", "Mellat", "+19999920000", "09999920000123")) {
            assertNull(fake, BankTexts.read(fake, text))
        }
        for (same in listOf("+989999920000", "989999920000", "00989999920000", "09999920000", "9999920000")) assertEquals(Bank.Saman, Bank.of(same))
        assertEquals(Bank.Mellat, Bank.of(" BANK  MELLAT "))
        assertEquals(Bank.Melli, Bank.of("+98700717"))
    }

    @Test
    fun otherTextsFromABankStayOrdinary() {
        assertNull(BankTexts.read(saman, "بانک سامان\nورود به درگاه بانکی\n1405/4/2 \n20:20:53\n"))
        assertNull(BankTexts.read(saman, "بانک سامان\nتا 50,000,000 ریال جایزه برای هر خرید با کارت سامان"))
        assertNull(BankTexts.read("Bank Mellat", "بانک ملت\nمشتری گرامی مبلغ 300,000 ریال به ازای هر حساب، کسر خواهد شد."))
    }

    @Test
    fun timeLeftOnACode() {
        // 10:15:00 in Iran is 06:45:00 UTC.
        val at = 1_790_000_000_000L / 86_400_000L * 86_400_000L + (6 * 60 + 45) * 60_000L
        fun code(second: Int?) = BankCode(Bank.Saman, "518204", 1, expiresAtSecond = second)
        assertEquals(103_000L, code(37_003).millisLeft(at))
        assertNull("not said", code(null).millisLeft(at))
        assertNull("already over", code(36_890).millisLeft(at))
        assertNull("an hour off: the phone's clock is wrong", code(40_500).millisLeft(at))
        // 23:59:30, ending at 00:01:00.
        val lateEvening = at + ((13 * 60 + 44) * 60 + 30) * 1_000L
        assertEquals(90_000L, code(60).millisLeft(lateEvening))
    }

    private fun move(id: Long, at: Long, incoming: Boolean, rials: Long = 1_000_000, bank: Bank = Bank.Saman, account: String = "1", kind: BankMovement.Kind = BankMovement.Kind.Other) =
        Dated(BankMovement(bank, account, incoming, rials, null, kind), at, id, "x")

    @Test
    fun aWithdrawalFindsItsCode() {
        fun code(id: Long, at: Long, rials: Long = 1_000_000, bank: Bank = Bank.Saman) = Dated(BankCode(bank, "111111", rials, payee = "$id"), at, id, "x")
        val paid = move(9, at = 1_000_000, incoming = false)
        assertEquals(2L, BankLinks.codeFor(paid, listOf(code(1, 900_000), code(2, 990_000)))?.messageId)
        assertNull("another amount", BankLinks.codeFor(paid, listOf(code(1, 990_000, rials = 999))))
        assertNull("another bank", BankLinks.codeFor(paid, listOf(code(1, 990_000, bank = Bank.Mellat))))
        assertNull("too long ago", BankLinks.codeFor(paid, listOf(code(1, 300_000))))
        assertNull("a deposit", BankLinks.codeFor(move(9, 1_000_000, incoming = true), listOf(code(1, 990_000))))
        assertNull("a fee", BankLinks.codeFor(move(9, 1_000_000, incoming = false, kind = BankMovement.Kind.Fee), listOf(code(1, 990_000))))
    }

    @Test
    fun aMoveBetweenOwnAccountsFindsItsOtherSide() {
        val out = move(1, at = 100_000, incoming = false)
        assertEquals(2L, BankLinks.otherSide(out, listOf(out, move(2, 123_000, true, bank = Bank.Mellat)))?.messageId)
        assertEquals("the other account at the same bank", 2L, BankLinks.otherSide(out, listOf(move(2, 97_000, true, account = "2")))?.messageId)
        assertNull("the same account", BankLinks.otherSide(out, listOf(move(2, 101_000, true))))
        assertNull("the same direction", BankLinks.otherSide(out, listOf(move(2, 101_000, false, account = "2"))))
        assertNull("another amount", BankLinks.otherSide(out, listOf(move(2, 101_000, true, rials = 5, account = "2"))))
        assertNull("minutes later", BankLinks.otherSide(out, listOf(move(2, 300_000, true, account = "2"))))
    }
}
