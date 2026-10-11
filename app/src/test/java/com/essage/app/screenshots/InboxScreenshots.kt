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

class InboxScreenshots(dark: Boolean) : ScreenshotTest(dark) {
    private fun inbox(name: String, state: InboxUiState, rtl: Boolean = false, fontScale: Float = 1f) =
        snap(name, rtl = rtl, fontScale = fontScale) {
            InboxContent(
                state = state,
                snackbar = remember { EssageSnackbarHostState() },
                onOpenConversation = {},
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
    fun persianRtl() = inbox("inbox-persian-rtl", Fakes.inboxPersian, rtl = true)

    @Test
    fun fontScale() = inbox("inbox-fontscale-150", Fakes.inboxPopulated, fontScale = 1.5f)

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
    fun otpPopup() = snap("otp-popup", advanceMillis = 1_500) {
        // A hand-driven clock: the spring-in finishes, the 8 s auto-dismiss doesn't fire.
        Box {
            InboxContent(
                state = Fakes.inboxPopulated,
                snackbar = remember { EssageSnackbarHostState() },
                onOpenConversation = {},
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
                OtpCard(sender = "Google", code = "482913", initiallyCopied = false, onCopy = {}, onDismissed = {})
            }
        }
    }
}
