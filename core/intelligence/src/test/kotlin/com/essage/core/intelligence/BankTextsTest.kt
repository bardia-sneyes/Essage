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
        assertEquals(BankCode(Bank.Saman, "518204", 3_200_000, card = "603799******4321", expiresAtSecond = 37_003), card)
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

    private fun checkMove(sender: String, text: String, bank: Bank, account: String, incoming: Boolean, rials: Long, balance: Long?, kind: BankMovement.Kind = BankMovement.Kind.Other) =
        assertEquals(text, BankMovement(bank, account, incoming, rials, balance, kind), BankTexts.read(sender, text))

    @Test
    fun theCardNumberLinesOfMellatMelliAndSaman() {
        checkMove("6104", "ملت\n\nحساب1234567\n\nبرداشت5,100,000\n\nمانده75,000,000", Bank.Mellat, "1234567", false, 5_100_000, 75_000_000)
        checkMove("6104", "ملت\n\nواریز سود کوتاه مدت\n\nحساب1234567\n\nمبلغ7,340,000\n\n05/05/24", Bank.Mellat, "1234567", true, 7_340_000, null, BankMovement.Kind.Interest)
        checkMove("6037", "بانك ملي ايران\nانتقال:1,100,000-\nحساب:12345\nمانده:43,000,000\n1119-13:20", Bank.Melli, "12345", false, 1_100_000, 43_000_000, BankMovement.Kind.Transfer)
        assertEquals(Bank.Saman, Bank.of("6219"))
        assertNull("a shop's longer number", Bank.of("610433"))
        assertNull(BankTexts.read("6104", "بانک ملت\nرمز پویا: 123456\nمبلغ 1,100,000 ریال\nمانده 2,900,000 ریال"))
    }

    @Test
    fun pasargadFeeAndResalat() {
        checkMove(
            "B.Pasargad",
            "*بانک پاسارگاد* کارمزد پیامک بانکی 6 ماهه اول سال 1405 برداشت از: 111.8000.1234567.1 مبلغ: 35,000 ریال 05/11/01_21:40 موجودی: 3,690,000 ریال",
            Bank.Pasargad, "111.8000.1234567.1", false, 35_000, 3_690_000, BankMovement.Kind.Fee,
        )
        checkMove("ResalatBank", "10.1234567.1\n-210,000,000\n10/04_17:26\nمانده: 1,700,000", Bank.Resalat, "10.1234567.1", false, 210_000_000, 1_700_000)
    }

    @Test
    fun sepahPurchasesDepositsAndGroupPayments() {
        checkMove("6715000", "بانک سپه\nخريد اينترنتي: 860,000\nحساب : 1234567890123\nمانده:29,800,000\n5/13-10:53", Bank.Sepah, "1234567890123", false, 860_000, 29_800_000, BankMovement.Kind.Purchase)
        checkMove("6715000", "بانک سپه\nخريد پايانه فروش: 6,160,000\nحساب : 1234567890123\nمانده:12,400,000\n6/14-15:54", Bank.Sepah, "1234567890123", false, 6_160_000, 12_400_000, BankMovement.Kind.Purchase)
        checkMove("6715000", "بانک سپه\nواريز:93,200,000ريال\nحساب:1234567890123\nمانده:80,800,000\n10/15-07:12\nانتقال وجه پايا", Bank.Sepah, "1234567890123", true, 93_200_000, 80_800_000, BankMovement.Kind.Transfer)
        checkMove("6715000", "بانک سپه\nپرداخت گروهي\nحساب: 1234567890123\nمبلغ:63,900,000\nمانده:699,100,000\nزمان:1405/5/28\nواريز گروهي", Bank.Sepah, "1234567890123", true, 63_900_000, 699_100_000)
        assertNull(BankTexts.read("6715000", "بانک سپه\nورود به موبايل بانک\n1405/9/17\n13:24"))
    }

    @Test
    fun saderat() {
        checkMove("98700719", "پايا: 9,350,000+ حساب: 12345 مانده: 56,800,000 0713 - 22:30", Bank.Saderat, "12345", true, 9_350_000, 56_800_000, BankMovement.Kind.Transfer)
        // A shop's card reader, not a Paya transfer.
        checkMove("BankSaderat", "پايانه فروش: 3,690,000- حساب: 12345 مانده:26,000,000 0315 - 16:25", Bank.Saderat, "12345", false, 3_690_000, 26_000_000, BankMovement.Kind.Purchase)
        checkMove("+98700719", "انتقال: 54,000,000+\nحساب:12345\nمانده:373,200,000\n1116 - 15:19", Bank.Saderat, "12345", true, 54_000_000, 373_200_000, BankMovement.Kind.Transfer)
        checkMove("+98 9870 0719", "کارت:1234\nبازپرداخت/واریز:14,000,000\nمانده:45,600,000\n1405/11/19 08:41:44", Bank.Saderat, "1234", true, 14_000_000, 45_600_000)
        checkMove("+989830009419", "کارت:1234\nخرید شتابي:8,700,000\nمانده:13,100,000\n1405/09/27 21:25:18", Bank.Saderat, "1234", false, 8_700_000, 13_100_000, BankMovement.Kind.Purchase)
        assertNull("which way it went isn't said", BankTexts.read("98700719", "کارت:1234\nاصلاحیه:8,700,000\nمانده:13,100,000"))
    }

    @Test
    fun tejarat() {
        val s = "TejaratBank"
        checkMove(s, "بانک تجارت\nکارت: 1234567890\nنوع تراکنش: خريد شتابي\nمبلغ: 4,970,000 ريال\nمانده: 7,630,000 ريال\n1405/06/19 - 09:23", Bank.Tejarat, "1234567890", false, 4_970_000, 7_630_000, BankMovement.Kind.Purchase)
        checkMove(s, "بانک تجارت\nکارت: 1234***567890*\nنوع تراکنش: انتقال به شتابي\nمبلغ: 8,400,000 ريال\nمانده: 2,940,000 ريال\n1405/08/02 - 21:27", Bank.Tejarat, "1234567890", false, 8_400_000, 2_940_000, BankMovement.Kind.Transfer)
        checkMove(s, "بانک تجارت\nکارت: 1234567890\nنوع تراکنش: بازپرداخت/واريز (0_TEST_1)\nمبلغ: 650,000 ريال\nمانده: 5,560,000 ريال\n1405/05/13 - 21:37", Bank.Tejarat, "1234567890", true, 650_000, 5_560_000)
        checkMove(s, "*بانک تجارت*\nحساب: 0123456789012\nبرداشت: 220,000 ریال\nاز طريق: پایانه فروش\nمانده: 134,200,000 ریال\n1405/02/19\n15:29", Bank.Tejarat, "0123456789012", false, 220_000, 134_200_000, BankMovement.Kind.Purchase)
        assertEquals(BankCode(Bank.Tejarat, "48213967", 4_970_000, payee = "فروشگاه نمونه"), BankTexts.read(s, "خرید\nفروشگاه نمونه\nمبلغ 4,970,000\nرمز 48213967\nتاریخ 1405/09/24 19:44:56"))
        assertEquals(BankCode(Bank.Tejarat, "08561234", 8_400_000, card = "603799******4321"), BankTexts.read(s, "انتقال به\n6037994321\nمبلغ 8,400,000\nرمز 08561234\nتاریخ 1405/11/10 17:49:41"))
    }

    @Test
    fun maskan() {
        val s = "Bank Maskan"
        checkMove(s, "خريد اينترنت:\u200E-50,910,000\u200E\nحساب:1234567890123\nمانده:355,500,000\n0805-22:10", Bank.Maskan, "1234567890123", false, 50_910_000, 355_500_000, BankMovement.Kind.Purchase)
        checkMove(s, "انتقال:+410,000,000\nمانده:7,708,300,000\n1027-20:23", Bank.Maskan, "", true, 410_000_000, 7_708_300_000, BankMovement.Kind.Transfer)
        assertEquals(BankCode(Bank.Maskan, "079212", 50_910_000, payee = "فروشگاه نمونه"), BankTexts.read(s, "بانک مسکن\nخرید\nفروشگاه نمونه\nمبلغ: 50910000\nرمز: 079212"))
        assertEquals(BankCode(Bank.Maskan, "073915", 210_000_000), BankTexts.read(s, "انتقال\nمبلغ 210,000,000\nرمز 073915"))
    }

    @Test
    fun refahBluNovinAndKhavarmianeh() {
        checkMove("Refah  Bank", "بانک رفاه\nواریز مبلغ 5,500,000 ریال\nمانده 48,000,000 ریال", Bank.Refah, "", true, 5_500_000, 48_000_000)
        checkMove("100031", "بانک رفاه\nحساب1234567\nپایا69,200,000+\nمانده128,500,000\n10/16-21:29", Bank.Refah, "1234567", true, 69_200_000, 128_500_000, BankMovement.Kind.Transfer)
        assertNull("no sign, no direction", BankTexts.read("RefahBank", "بانک رفاه\nحساب1234567\nکارت3,690,000\nمانده511,600,000"))
        assertNull(Bank.of("Tel100031"))

        val blu = "+989999987641"
        checkMove(blu, "بلو\nواریز پول\nنمونه عزیز، 360,000,000 ریال به حساب شما نشست.\nموجودی: 7,434,000,000 ریال\n۱۶:۵۳\n۱۴۰۵.۰۳.۰۲", Bank.Blu, "", true, 360_000_000, 7_434_000_000)
        checkMove(blu, "بلو\nانتقال پول\n نمونه عزیز، 12,900,000 ریال از حساب شما پرید.\n موجودی: 2,135,000,000 ریال\n۰۷:۱۳\n۱۴۰۵.۱۰.۰۳", Bank.Blu, "", false, 12_900_000, 2_135_000_000, BankMovement.Kind.Transfer)
        assertNull("nothing has left yet", BankTexts.read(blu, "بلو\nبررسی درخواست انتقال\nنمونه عزیز، در حال بررسی انتقال مبلغ 4,700,000,000 ریال از حساب شما به حساب **** هستیم."))
        assertNull(BankTexts.read(blu, "بلو بانک\nخوش آمدید\nموجودی: 2,700,000 ریال"))

        checkMove("ENBank", "برداشت: 111-800-1234567-1\n-5,250,000ريال\nمانده:882,500,000ريال\n5/12-20:37\nمرکزآواي نوين:02100000000", Bank.EghtesadNovin, "111-800-1234567-1", false, 5_250_000, 882_500_000)

        val khavar = "+9820004861"
        checkMove(khavar, "بانک خاورمیانه\nبرداشت وجه از خودپرداز\n-6,050,000\n020/000012345\nمانده 686,900,000\n02/24\n09:30", Bank.Khavarmianeh, "", false, 6_050_000, 686_900_000)
        checkMove(khavar, "بانک خاورمیانه\n0**/********5\n+2,900,000\n05/16\n14:31\nمانده **********\nواریز پایا", Bank.Khavarmianeh, "", true, 2_900_000, null, BankMovement.Kind.Transfer)
        checkMove(khavar, "بانک خاورمیانه\nخرید با کارت 1234\n-8,900,000\n0**/********5\nمانده **********\n03/16\n11:38", Bank.Khavarmianeh, "", false, 8_900_000, null, BankMovement.Kind.Purchase)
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
