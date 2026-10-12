package com.essage.app.screenshots

import com.essage.app.conversation.ConversationMenu
import org.junit.Test

/** The conversation menu with the system Notifications and Bubble entries. */
class NotificationScreenshots(dark: Boolean) : ScreenshotTest(dark) {

    @Test
    fun conversationMenu() = snap("conversation-menu", screen = true) {
        ConversationMenu(
            muted = false,
            canBlock = true,
            blocked = false,
            onDismiss = {},
            onSchedule = {},
            onMute = {},
            onBlock = {},
            onNotifications = {},
            onBubble = {},
        )
    }

    /** Inside a bubble there is no Bubble entry; Persian, right to left. */
    @Test
    fun conversationMenuInBubbleRtl() = snap("conversation-menu-bubble-rtl", rtl = true, screen = true) {
        ConversationMenu(
            muted = true,
            canBlock = false,
            blocked = false,
            onDismiss = {},
            onSchedule = {},
            onMute = {},
            onBlock = {},
            onNotifications = {},
            onBubble = null,
        )
    }
}
