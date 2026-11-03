package com.essage.app.settings

import android.content.Context
import androidx.core.content.edit
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.intelligence.SpamOptions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** How long a copied one-time code stays on the clipboard. */
enum class ClipboardClear(val millis: Long) {
    Off(0L),
    OneMinute(60_000L),
    FiveMinutes(300_000L),
}

/** How old a one-time code message must be before it is deleted by itself. */
enum class CodeAutoDelete(val millis: Long) {
    Off(0L),
    FifteenMinutes(15 * 60_000L),
    OneHour(60 * 60_000L),
    TwentyFourHours(24 * 60 * 60_000L),
    SevenDays(7 * DAY_MILLIS),
    ThirtyDays(30 * DAY_MILLIS),
}

private const val DAY_MILLIS = 24 * 60 * 60_000L

/** How old a message judged spam must be before it is deleted by itself. */
enum class SpamAutoDelete(val millis: Long) {
    Off(0L),
    SevenDays(7 * DAY_MILLIS),
    ThirtyDays(30 * DAY_MILLIS),
}

/** How old any message must be before it is deleted by itself (starred and pinned stay). */
enum class OldMessagesAutoDelete(val millis: Long) {
    Off(0L),
    SixMonths(182 * DAY_MILLIS),
    OneYear(365 * DAY_MILLIS),
    TwoYears(730 * DAY_MILLIS),
}

/** What a message notification shows of the text. */
enum class NotificationPreview {
    /** Sender and text, everywhere. */
    Show,

    /** Sender and text once unlocked; "New message" on the lock screen. */
    HideOnLockScreen,

    /** "New message" only, even unlocked. */
    Hide,
}

/** When Essage asks for the fingerprint, face or screen lock again after leaving it. */
enum class LockAfter(val millis: Long) {
    Immediately(0L),
    OneMinute(60_000L),
    FiveMinutes(5 * 60_000L),
    FifteenMinutes(15 * 60_000L),
}

/** When the card under a message with a link is fetched. */
enum class LinkPreviews {
    On,
    WifiOnly,
    Off,
}

/** Essage's own text size, applied on top of the system font size (see EssageTheme.textScale). */
enum class TextSize(val scale: Float) {
    Small(0.9f),
    Default(1.0f),
    Large(1.15f),
    ;

    companion object {
        /**
         * The step saved under [name]; the default for anything unknown. The retired Larger and
         * Largest steps come back as Large, the biggest one left.
         */
        fun fromName(name: String?): TextSize = when (name) {
            "Larger", "Largest" -> Large
            else -> entries.firstOrNull { it.name == name } ?: Default
        }
    }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val textSize: TextSize = TextSize.Default,
    val otpAutoCopy: Boolean = false,
    val otpOverlay: Boolean = true,
    val otpHideOnLockScreen: Boolean = true,
    /** Wipe a copied code from the clipboard after this long (only if it is still there). */
    val otpClearClipboard: ClipboardClear = ClipboardClear.OneMinute,
    /** Delete code messages from the phone once they are this old. */
    val otpAutoDelete: CodeAutoDelete = CodeAutoDelete.Off,
    /** Leave threads whose latest message is a code out of "All" (they stay under "Codes"). */
    val otpHideFromInbox: Boolean = false,
    /** Ask carriers for "delivered" reports on texts and MMS. */
    val deliveryReports: Boolean = false,
    /** Fetch incoming pictures and group messages straight away. */
    val autoDownloadMms: Boolean = true,
    /** SIM to send from when the thread has no history; -1 follows the system default. */
    val preferredSubscriptionId: Int = -1,
    /** Put MMS pictures and video into backups (makes the file much bigger). */
    val backupIncludeMedia: Boolean = false,
    /** Post notifications for texts judged spam on arrival (off: they arrive silently). */
    val notifySpam: Boolean = false,
    /**
     * Judge each message on its own: a text with a filtered word or phrase is hidden from its
     * conversation and never notifies, instead of sending the whole conversation to Spam.
     */
    val spamHideEachMessage: Boolean = false,
    /** Saved contacts go through the spam checks too (off: only the spam numbers list applies to them). */
    val spamCheckContacts: Boolean = false,
    /** Keep Claude Code agents connected while Essage is closed (a quiet ongoing notification). */
    val agentsInBackground: Boolean = false,
    /** Ask for the fingerprint, face or screen lock to open Essage. */
    val appLock: Boolean = false,
    val lockAfter: LockAfter = LockAfter.OneMinute,
    val notificationPreview: NotificationPreview = NotificationPreview.Show,
    val linkPreviews: LinkPreviews = LinkPreviews.On,
    val spamAutoDelete: SpamAutoDelete = SpamAutoDelete.Off,
    val oldMessagesAutoDelete: OldMessagesAutoDelete = OldMessagesAutoDelete.Off,
) {
    /** How the spam lists are applied, for core:data's [com.essage.core.data.SpamLists]. */
    val spamOptions: SpamOptions get() = SpamOptions(hideEachMessage = spamHideEachMessage, checkContacts = spamCheckContacts)
}

/** SharedPreferences-backed settings, observable as one [StateFlow]. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())

    val settings: StateFlow<AppSettings> = state.asStateFlow()

    /** Snapshot for receivers and other non-UI callers. */
    val current: AppSettings get() = state.value

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = synchronized(this) {
            val value = transform(state.value)
            state.value = value
            value
        }
        prefs.edit {
            putString(KEY_THEME, next.themeMode.name)
            putString(KEY_TEXT_SIZE, next.textSize.name)
            remove(LEGACY_DYNAMIC) // the wallpaper accent option is gone for good
            putBoolean(KEY_AUTO_COPY, next.otpAutoCopy)
            putBoolean(KEY_OVERLAY, next.otpOverlay)
            putBoolean(KEY_HIDE_LOCK, next.otpHideOnLockScreen)
            putString(KEY_CLEAR_CLIPBOARD, next.otpClearClipboard.name)
            putString(KEY_AUTO_DELETE, next.otpAutoDelete.name)
            putBoolean(KEY_HIDE_FROM_INBOX, next.otpHideFromInbox)
            putBoolean(KEY_DELIVERY_REPORTS, next.deliveryReports)
            putBoolean(KEY_AUTO_DOWNLOAD_MMS, next.autoDownloadMms)
            putInt(KEY_PREFERRED_SUB, next.preferredSubscriptionId)
            putBoolean(KEY_BACKUP_MEDIA, next.backupIncludeMedia)
            putBoolean(KEY_NOTIFY_SPAM, next.notifySpam)
            putBoolean(KEY_SPAM_HIDE_EACH, next.spamHideEachMessage)
            putBoolean(KEY_SPAM_CHECK_CONTACTS, next.spamCheckContacts)
            putBoolean(KEY_AGENTS_BACKGROUND, next.agentsInBackground)
            putBoolean(KEY_APP_LOCK, next.appLock)
            putString(KEY_LOCK_AFTER, next.lockAfter.name)
            putString(KEY_NOTIFICATION_PREVIEW, next.notificationPreview.name)
            putString(KEY_LINK_PREVIEWS, next.linkPreviews.name)
            putString(KEY_SPAM_AUTO_DELETE, next.spamAutoDelete.name)
            putString(KEY_OLD_AUTO_DELETE, next.oldMessagesAutoDelete.name)
        }
    }

    private fun read(): AppSettings {
        val defaults = AppSettings()
        val theme = prefs.getString(KEY_THEME, null)
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
            ?: defaults.themeMode
        return AppSettings(
            themeMode = theme,
            textSize = TextSize.fromName(prefs.getString(KEY_TEXT_SIZE, null)),
            otpAutoCopy = prefs.getBoolean(KEY_AUTO_COPY, defaults.otpAutoCopy),
            otpOverlay = prefs.getBoolean(KEY_OVERLAY, defaults.otpOverlay),
            otpHideOnLockScreen = prefs.getBoolean(KEY_HIDE_LOCK, defaults.otpHideOnLockScreen),
            otpClearClipboard = prefs.getString(KEY_CLEAR_CLIPBOARD, null)
                ?.let { name -> ClipboardClear.entries.firstOrNull { it.name == name } }
                ?: defaults.otpClearClipboard,
            otpAutoDelete = prefs.getString(KEY_AUTO_DELETE, null)
                ?.let { name -> CodeAutoDelete.entries.firstOrNull { it.name == name } }
                ?: defaults.otpAutoDelete,
            otpHideFromInbox = prefs.getBoolean(KEY_HIDE_FROM_INBOX, defaults.otpHideFromInbox),
            deliveryReports = prefs.getBoolean(KEY_DELIVERY_REPORTS, defaults.deliveryReports),
            autoDownloadMms = prefs.getBoolean(KEY_AUTO_DOWNLOAD_MMS, defaults.autoDownloadMms),
            preferredSubscriptionId = prefs.getInt(KEY_PREFERRED_SUB, defaults.preferredSubscriptionId),
            backupIncludeMedia = prefs.getBoolean(KEY_BACKUP_MEDIA, defaults.backupIncludeMedia),
            notifySpam = prefs.getBoolean(KEY_NOTIFY_SPAM, defaults.notifySpam),
            spamHideEachMessage = prefs.getBoolean(KEY_SPAM_HIDE_EACH, defaults.spamHideEachMessage),
            spamCheckContacts = prefs.getBoolean(KEY_SPAM_CHECK_CONTACTS, defaults.spamCheckContacts),
            agentsInBackground = prefs.getBoolean(KEY_AGENTS_BACKGROUND, defaults.agentsInBackground),
            appLock = prefs.getBoolean(KEY_APP_LOCK, defaults.appLock),
            lockAfter = enumOf(KEY_LOCK_AFTER, defaults.lockAfter),
            notificationPreview = enumOf(KEY_NOTIFICATION_PREVIEW, defaults.notificationPreview),
            linkPreviews = enumOf(KEY_LINK_PREVIEWS, defaults.linkPreviews),
            spamAutoDelete = enumOf(KEY_SPAM_AUTO_DELETE, defaults.spamAutoDelete),
            oldMessagesAutoDelete = enumOf(KEY_OLD_AUTO_DELETE, defaults.oldMessagesAutoDelete),
        )
    }

    private inline fun <reified E : Enum<E>> enumOf(key: String, default: E): E {
        val name = prefs.getString(key, null) ?: return default
        return enumValues<E>().firstOrNull { it.name == name } ?: default
    }

    private companion object {
        const val KEY_THEME = "theme_mode"
        const val KEY_TEXT_SIZE = "text_size"

        /** Written by older versions; never read, removed on the next save. */
        const val LEGACY_DYNAMIC = "dynamic_color"
        const val KEY_AUTO_COPY = "otp_auto_copy"
        const val KEY_OVERLAY = "otp_overlay"
        const val KEY_HIDE_LOCK = "otp_hide_lock_screen"
        const val KEY_CLEAR_CLIPBOARD = "otp_clear_clipboard"
        const val KEY_AUTO_DELETE = "otp_auto_delete"
        const val KEY_HIDE_FROM_INBOX = "otp_hide_from_inbox"
        const val KEY_DELIVERY_REPORTS = "delivery_reports"
        const val KEY_AUTO_DOWNLOAD_MMS = "auto_download_mms"
        const val KEY_PREFERRED_SUB = "preferred_subscription_id"
        const val KEY_BACKUP_MEDIA = "backup_include_media"
        const val KEY_NOTIFY_SPAM = "notify_spam"
        const val KEY_SPAM_HIDE_EACH = "spam_hide_each_message"
        const val KEY_SPAM_CHECK_CONTACTS = "spam_check_contacts"
        const val KEY_AGENTS_BACKGROUND = "agents_in_background"
        const val KEY_APP_LOCK = "app_lock"
        const val KEY_LOCK_AFTER = "lock_after"
        const val KEY_NOTIFICATION_PREVIEW = "notification_preview"
        const val KEY_LINK_PREVIEWS = "link_previews"
        const val KEY_SPAM_AUTO_DELETE = "spam_auto_delete"
        const val KEY_OLD_AUTO_DELETE = "old_messages_auto_delete"
    }
}
