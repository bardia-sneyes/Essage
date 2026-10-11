package com.essage.app.screenshots

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.essage.app.otp.CodePickSheetContent
import com.essage.app.settings.AppSettings
import com.essage.app.settings.BackupSectionContent
import com.essage.app.settings.BackupState
import com.essage.app.settings.ClipboardClear
import com.essage.app.settings.CodeAutoDelete
import com.essage.app.settings.SettingsContent
import com.essage.core.designsystem.theme.EssageTheme
import com.essage.core.otp.OtpDetector
import org.junit.Test
import org.robolectric.annotation.Config

class OtpOptionsScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    /** Settings with the one-time code options set away from their defaults. */
    @Test
    @Config(qualifiers = TALL)
    fun settingsCodes() = snap("settings-codes") {
        SettingsContent(
            settings = AppSettings(
                otpOverlay = true,
                otpAutoCopy = true,
                otpClearClipboard = ClipboardClear.FiveMinutes,
                otpAutoDelete = CodeAutoDelete.OneHour,
                otpHideFromInbox = true,
            ),
            canOverlay = true,
            isDefault = true,
            sims = Fakes.twoSims,
            version = "0.0.1-dev",
            onUpdate = {},
            onBack = {},
            onOpenCatalog = {},
            onOpenBlocked = {},
            onOpenScheduled = {},
            onAllowOverlay = {},
            onTestPopup = {},
            onMakeDefault = {},
            backupSection = {
                BackupSectionContent(
                    state = BackupState.Idle,
                    includeMedia = false,
                    onIncludeMediaChange = {},
                    onExport = {},
                    onImport = {},
                    onCancel = {},
                    onDismiss = {},
                )
            },
        )
    }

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
