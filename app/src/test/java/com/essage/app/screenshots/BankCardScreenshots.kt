package com.essage.app.screenshots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import com.essage.app.bank.BankFace
import com.essage.app.bank.MoneyCard
import com.essage.app.bank.PaymentInfo
import com.essage.app.brands.BrandLogos
import com.essage.app.otp.PopupCard
import com.essage.app.otp.PopupContent
import com.essage.app.settings.AppSettings
import com.essage.app.settings.SettingsActions
import com.essage.app.settings.SettingsPage
import com.essage.app.settings.SettingsPageContent
import com.essage.app.settings.SettingsSystem
import com.essage.core.intelligence.BankMovement
import com.essage.core.telephony.Brand
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.File
import org.junit.Test
import org.robolectric.annotation.Config

/** The popups about money, with made-up banks, shops and amounts. */
class BankCardScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private val blue = BankFace("Example Bank", Brand("a", "Example Bank", 0xFFFFFFFF.toInt(), 0xFFF4F4F4.toInt(), logo(0xFF1565C0.toInt(), round = true)))
    private val green = BankFace("Sample Bank", Brand("b", "Sample Bank", 0xFF00695C.toInt(), 0xFF00695C.toInt(), logo(Color.WHITE, round = false)))
    private val plain = BankFace("Bank Mellat")
    private val blueFa = blue.copy(name = "بانک نمونه")
    private val greenFa = green.copy(name = "بانک مثال")

    private fun logo(argb: Int, round: Boolean): String {
        val bitmap = Bitmap.createBitmap(288, 288, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = argb }
        Canvas(bitmap).apply {
            if (round) {
                drawCircle(120f, 144f, 48f, paint)
                drawRoundRect(140f, 96f, 208f, 192f, 16f, 16f, paint)
            } else {
                listOf(96f, 132f, 168f).forEachIndexed { i, x -> drawRoundRect(x, 180f - 36f * i, x + 24f, 204f, 8f, 8f, paint) }
            }
        }
        val file = File.createTempFile("logo", ".png").apply { deleteOnExit() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        checkNotNull(BrandLogos.load(file.path))
        return file.path
    }

    private fun code(bank: BankFace, payee: String?, card: String? = null) = PopupContent.Code(
        sender = bank.name,
        code = "482913",
        body = "482913",
        payment = PaymentInfo(12_400_000, payee, card, expiresAtUptime = SystemClock.uptimeMillis() + 120_000, messageId = 1),
        bank = bank,
    )

    private fun paid(bank: BankFace, payee: String?, incoming: Boolean = false, kind: BankMovement.Kind = BankMovement.Kind.Other) =
        MoneyCard.Movement(setOf(2), bank, incoming, 12_400_000, if (incoming) 173_600_000 else 186_000_000, if (incoming) 186_000_000 else 173_600_000, kind, payee, codeMessageId = 1)

    private fun moved(from: BankFace, to: BankFace) = MoneyCard.Moved(setOf(3, 4), from, to, 50_000_000, 123_600_000, 91_000_000)

    private fun popup(name: String, content: PopupContent, rtl: Boolean = false, fontScale: Float = 1f, tap: Boolean = false) {
        snap(name, rtl = rtl, fontScale = fontScale, advanceMillis = 1_800) {
            Box(Modifier.fillMaxWidth().statusBarsPadding()) { PopupCard(content, onDismissed = {}) }
        }
        if (tap) {
            compose.onRoot().performTouchInput { click(Offset(width / 2f, 260f)) }
            compose.mainClock.advanceTimeBy(900)
            compose.onRoot().captureRoboImage(path("$name-exact"))
        }
    }

    @Test
    fun paymentCode() = popup("bank-code", code(blue, "Barg Bookstore"))

    @Test
    fun transferCode() = popup("bank-code-transfer", code(plain, null, "621986******4410"), fontScale = 1.5f)

    @Test
    fun receipt() = popup("bank-receipt", PopupContent.Money(paid(blue, "Barg Bookstore")), tap = true)

    @Test
    fun purchase() = popup("bank-purchase", PopupContent.Money(paid(plain, null, kind = BankMovement.Kind.Purchase)))

    @Test
    fun deposit() = popup("bank-deposit", PopupContent.Money(paid(green, null, incoming = true)))

    @Test
    fun hugeAmountFits() = popup(
        "bank-huge",
        PopupContent.Money(MoneyCard.Movement(setOf(2), blue, true, 12_345_678_901_230, 1_000, 12_345_678_902_230, BankMovement.Kind.Transfer)),
        fontScale = 1.5f,
        tap = true,
    )

    @Test
    fun ownMove() = popup("bank-moved", PopupContent.Money(moved(blue, green)), tap = true)

    @Test
    fun overnight() = popup("bank-overnight", PopupContent.Money(MoneyCard.Overnight(setOf(5, 6), listOf(MoneyCard.Overnight.Account(blue, 80_000_000, 3, 120_000_000, 200_000_000)))))

    @Test
    fun overnightTwoBanks() = popup(
        "bank-overnight-two",
        PopupContent.Money(
            MoneyCard.Overnight(
                setOf(5, 6),
                listOf(
                    MoneyCard.Overnight.Account(blue, 80_000_000, 3, 120_000_000, 200_000_000),
                    MoneyCard.Overnight.Account(green, 4_500_000, 1, null, 30_000_000),
                ),
            ),
        ),
    )

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun paymentCodePersian() = popup("bank-code-fa", code(blueFa, "کتاب‌فروشی برگ"), rtl = true)

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun transferCodePersian() = popup("bank-code-transfer-fa", code(blueFa, null, "621986******4410"), rtl = true)

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun receiptPersian() = popup("bank-receipt-fa", PopupContent.Money(paid(blueFa, "کتاب‌فروشی برگ")), rtl = true, tap = true)

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun ownMovePersian() = popup("bank-moved-fa", PopupContent.Money(moved(blueFa, greenFa)), rtl = true)

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun overnightPersian() = popup("bank-overnight-fa", PopupContent.Money(MoneyCard.Overnight(setOf(5), listOf(MoneyCard.Overnight.Account(blueFa, 80_000_000, 3, 120_000_000, 200_000_000)))), rtl = true)

    /** The code's card becomes its receipt where it is, frame by frame. */
    @Test
    fun codeTurnsIntoReceipt() {
        var content by mutableStateOf<PopupContent>(code(blue, "Barg Bookstore"))
        snap("bank-turn-1", advanceMillis = 1_500) {
            Box(Modifier.fillMaxWidth().statusBarsPadding()) { PopupCard(content, onDismissed = {}) }
        }
        content = PopupContent.Money(paid(blue, "Barg Bookstore"))
        compose.waitForIdle()
        listOf(120L, 200L, 1_200L).forEachIndexed { i, step ->
            compose.mainClock.advanceTimeBy(step)
            compose.onRoot().captureRoboImage(path("bank-turn-${i + 2}"))
        }
    }

    private fun settings(name: String, rtl: Boolean = false) = snap(name, rtl = rtl, advanceMillis = 1_500) {
        SettingsPageContent(SettingsPage.Codes, AppSettings(), SettingsSystem(), SettingsActions(), onBack = {}, focusRow = "bank_minimum")
    }

    @Test
    fun settings() = settings("bank-settings")

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun settingsPersian() = settings("bank-settings-fa", rtl = true)
}
