package com.essage.app.notifications

import com.essage.app.settings.NotificationPreview

/**
 * Where a one-time code may be shown, decided once for every surface that shows one: the code
 * notification (its shade card and its lock-screen version) and the home screen widget.
 *
 * Message notifications follow the privacy setting only; a code does too, with these additions:
 * the "Hide on lock screen" choice for codes (Settings > Codes) and the app lock, which keep a code off
 * a locked phone and off the home screen, where it would sidestep the lock.
 */
data class CodePrivacy(
    /** The lock-screen version of the code notification carries a masked code. */
    val maskOnLockScreen: Boolean,
    /** The notification card in the shade is masked too, and has no Copy button ("Hide" previews). */
    val maskInShade: Boolean,
    /** The widget shows no code, sender or text. */
    val maskOnHomeScreen: Boolean,
) {
    companion object {
        val SHOW = CodePrivacy(maskOnLockScreen = false, maskInShade = false, maskOnHomeScreen = false)

        /**
         * @param hideOnLockScreen the codes setting "Hide on lock screen"
         */
        fun of(preview: NotificationPreview, appLock: Boolean, hideOnLockScreen: Boolean): CodePrivacy {
            val hidden = preview == NotificationPreview.Hide
            return CodePrivacy(
                maskOnLockScreen = hideOnLockScreen || appLock || preview != NotificationPreview.Show,
                maskInShade = hidden,
                maskOnHomeScreen = hidden || appLock,
            )
        }
    }
}
