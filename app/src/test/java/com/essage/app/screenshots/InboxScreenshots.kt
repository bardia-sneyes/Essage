package com.essage.app.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.essage.app.inbox.ArchivedContent
import com.essage.app.inbox.InboxContent
import com.essage.app.inbox.InboxUiState
import com.essage.app.otp.OtpCard
import com.essage.core.designsystem.component.EssageSnackbarHostState
import org.junit.Test
import org.robolectric.annotation.Config
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.essage.core.designsystem.component.AuroraBackground
import com.essage.core.designsystem.theme.EssageTheme
import com.github.takahirom.roborazzi.captureRoboImage

class InboxScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private fun inbox(name: String, state: InboxUiState, rtl: Boolean = false, fontScale: Float = 1f, textScale: Float = 1f) =
        snap(name, rtl = rtl, fontScale = fontScale, textScale = textScale) {
            InboxContent(
                state = state,
                snackbar = remember { EssageSnackbarHostState() },
                onOpenConversation = { _, _ -> },
                onNewMessage = {},
                onOpenSettings = {},
                onOpenSearch = {},
                onOpenArchived = {},
                onSelectFilter = {},
                onLongPress = {},
                onArchive = {},
                onDelete = {},
            )
        }

    @Test
    fun populated() = inbox("inbox-populated", Fakes.inboxPopulated)

    @Test
    fun empty() = inbox("inbox-empty", Fakes.inboxEmpty)

    @Test
    fun loading() = inbox("inbox-loading", Fakes.inboxLoading)

    @Test
    @Config(qualifiers = PERSIAN)
    fun persianRtl() = inbox("inbox-persian-rtl", Fakes.inboxPersian, rtl = true)

    @Test
    fun fontScale() = inbox("inbox-fontscale-150", Fakes.inboxPopulated, fontScale = 1.5f)

    /** Essage's "Large" text size (1.15) on top of a large system font size (1.3). */
    @Test
    fun largestText() = inbox("inbox-largest-text", Fakes.inboxPopulated, fontScale = 1.3f, textScale = 1.15f)

    @Test
    fun spamSection() = inbox("inbox-spam", Fakes.inboxSpam)

    @Test
    fun archived() = snap("archived") {
        ArchivedContent(
            state = Fakes.inboxPopulated.copy(archived = Fakes.inboxArchived),
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            onOpenConversation = {},
            onLongPress = {},
            onUnarchive = {},
            onDelete = {},
        )
    }

    @Test
    fun archivedEmpty() = snap("archived-empty") {
        ArchivedContent(
            state = Fakes.inboxEmpty,
            snackbar = remember { EssageSnackbarHostState() },
            onBack = {},
            onOpenConversation = {},
            onLongPress = {},
            onUnarchive = {},
            onDelete = {},
        )
    }

    /** The code popup as it lands over whatever app is open (here: the inbox). */
    @Test
    fun otpPopup() = otpPopupOver("otp-popup", body = null)

    /** With the message text, so "Not the code?" is offered; a bank's long name, copied already. */
    @Test
    fun otpPopupWithBody() = otpPopupOver(
        "otp-popup-body",
        body = "Your Northwind Savings Bank code is 48291377. Ref 5521. Don't share it.",
        sender = "Northwind Savings Bank",
        code = "48291377",
        copied = true,
    )

    private fun otpPopupOver(name: String, body: String?, sender: String = "Google", code: String = "482913", copied: Boolean = false) = snap(name, advanceMillis = 1_500) {
        // A hand-driven clock: the spring-in finishes, the 8 s auto-dismiss doesn't fire.
        Box {
            InboxContent(
                state = Fakes.inboxPopulated,
                snackbar = remember { EssageSnackbarHostState() },
                onOpenConversation = { _, _ -> },
                onNewMessage = {},
                onOpenSettings = {},
                onOpenSearch = {},
                onOpenArchived = {},
                onSelectFilter = {},
                onLongPress = {},
                onArchive = {},
                onDelete = {},
            )
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding(),
            ) {
                OtpCard(sender = sender, code = code, initiallyCopied = copied, onCopy = {}, onDismissed = {}, body = body)
            }
        }
    }

    /** The popup landing, frame by frame: card springs in, then the digits roll into place. */
    @Test
    fun otpAnimationStrip() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            EssageTheme(darkTheme = dark) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(330.dp)
                        .background(EssageTheme.colors.background),
                ) {
                    AuroraBackground(Modifier.fillMaxSize())
                    Box(Modifier.padding(top = 24.dp)) {
                        OtpCard(sender = "Google", code = "482913", initiallyCopied = false, onCopy = {}, onDismissed = {})
                    }
                }
            }
        }
        listOf(110L, 300L, 520L, 1_400L).forEachIndexed { index, at ->
            val step = at - listOf(0L, 110L, 300L, 520L)[index]
            compose.mainClock.advanceTimeBy(step)
            compose.onRoot().captureRoboImage(path("otp-anim-${index + 1}"))
        }
    }
}
