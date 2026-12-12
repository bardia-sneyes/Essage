package com.essage.app.screenshots

import com.essage.app.conversation.ConversationMenu
import com.essage.app.conversation.StopAdsDialog
import org.junit.Test
import org.robolectric.annotation.Config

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
            onStopAds = {},
        )
    }

    /** Inside a bubble there is no Bubble entry; Persian, right to left. */
    @Test
    @Config(qualifiers = PERSIAN)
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

    @Test
    fun stopAds() = snap("stop-ads", screen = true) { StopAdsDialog("+98 300 012 345", onReply = {}, onOperator = {}, onDismiss = {}) }

    @Test
    @Config(qualifiers = "fa-ldrtl-$PIXEL")
    fun stopAdsPersian() = snap("stop-ads-fa", rtl = true, screen = true) { StopAdsDialog("+98 300 012 345", onReply = {}, onOperator = {}, onDismiss = {}) }
}
