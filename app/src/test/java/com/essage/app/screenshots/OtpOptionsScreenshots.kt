package com.essage.app.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.essage.app.otp.CodePickSheetContent
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.otp.OtpDetector
import org.junit.Test
import org.robolectric.annotation.Config

class OtpOptionsScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    /** "That's not the code": the numbers of a message to choose from, the wrong one marked. */
    @Test
    fun pickTheRightCode() = snap("otp-pick-code") {
        val body = "Order 20481 shipped. Your Parcely code is 482913, valid for 10 minutes. Ref 7731."
        val numbers = OtpDetector.numbers(body)
        Box(Modifier.fillMaxSize().background(EssageTheme.colors.background)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)))
            CodePickSheetContent(
                body = body,
                numbers = numbers,
                selected = 1,
                onPick = { _, _ -> },
                onNoCode = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    @Test
    @Config(qualifiers = PERSIAN)
    fun pickTheRightCodeRtl() = snap("otp-pick-code-rtl", rtl = true) {
        val body = "کد تایید شما ۴۸۲۹۱۳ است. شماره سفارش ۲۰۴۸۱"
        Box(Modifier.fillMaxSize().background(EssageTheme.colors.background)) {
            CodePickSheetContent(
                body = body,
                numbers = OtpDetector.numbers(body),
                selected = 0,
                onPick = { _, _ -> },
                onNoCode = {},
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}
