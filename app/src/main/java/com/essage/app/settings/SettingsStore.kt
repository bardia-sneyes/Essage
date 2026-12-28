package com.essage.app.settings

import android.content.Context
import androidx.core.content.edit
import com.essage.core.designsystem.theme.ThemeMode
import com.essage.core.intelligence.AdsFilter
import com.essage.core.intelligence.MoneyOptions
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

/** Where bank cards ([AppSettings.bankMinimum]), or their question ([AppSettings.moneyMinimum]), start. */
enum class BankMinimum(val tomans: Long) {
    Every(0L),
    HundredThousand(100_000L),
    FiveHundredThousand(500_000L),
    OneMillion(1_000_000L),
    FiveMillion(5_000_000L),
    ;

    val rials: Long get() = tomans * 10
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
    val deliveryReports: Boolean = true,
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
    /** Which ads the on-device model hides, message by message (Settings > Spam filters). */
    val spamAds: AdsFilter = AdsFilter.Off,
    /** Ask for the fingerprint, face or screen lock to open Essage. */
    val appLock: Boolean = false,
    val lockAfter: LockAfter = LockAfter.OneMinute,
    val notificationPreview: NotificationPreview = NotificationPreview.Show,
    val linkPreviews: LinkPreviews = LinkPreviews.On,
    val spamAutoDelete: SpamAutoDelete = SpamAutoDelete.Off,
    val oldMessagesAutoDelete: OldMessagesAutoDelete = OldMessagesAutoDelete.Off,
    /** The setup tour has been through once (finished or skipped); until then it opens with the app. */
    val setupSeen: Boolean = false,
    /** A spam filter profile was picked in the setup tour (even "Show everything"). */
    val setupSpamChosen: Boolean = false,
    /** The "finish setting up" card at the top of Settings was put away. */
    val setupCardDismissed: Boolean = false,
    /** Ask GitHub about once a week whether a newer Essage is out (About > Updates). */
    val autoUpdateCheck: Boolean = true,
    /** Show listed businesses by name and logo instead of their number (downloads the list from GitHub). */
    val businessNames: Boolean = false,
    /** Show payments, withdrawals and deposits from known banks as popups over any app. */
    val bankCards: Boolean = true,
    /** The smallest withdrawal that gets a bank card; deposits always do. */
    val bankMinimum: BankMinimum = BankMinimum.Every,
    /** Keep a money book of the bank texts, and ask on their cards what a payment was for. */
    val money: Boolean = true,
    /** The smallest amount that asks for a label; smaller ones count as "Small amounts". */
    val moneyMinimum: BankMinimum = BankMinimum.FiveHundredThousand,
    /** The same for money that came in. */
    val moneyDepositMinimum: BankMinimum = BankMinimum.OneMillion,
    /** Bank cards ask; off, payments wait in Review. */
    val moneyAskOnCard: Boolean = true,
    /** The first unlock asks about payments made while the phone was locked. */
    val moneyAskAtUnlock: Boolean = true,
    /** The day of the Persian month a month of Financials starts on, 1 to 28. */
    val moneyMonthStart: Int = 1,
    /** Money sent to people counts as spending. */
    val moneyCountPeople: Boolean = false,
    /** Card sales settling early in the morning are filed as sales. */
    val moneyAutoSales: Boolean = true,
) {
    val moneyOptions: MoneyOptions
        get() = MoneyOptions(moneyMinimum.rials, moneyDepositMinimum.rials, moneyMonthStart.coerceIn(1, 28), moneyCountPeople, moneyAutoSales)

    /** Something shows over other apps, so the permission for it matters. */
    val anyPopup: Boolean get() = otpOverlay || bankCards

    /** How the spam lists are applied, for core:data's [com.essage.core.data.SpamLists]. */
    val spamOptions: SpamOptions get() = SpamOptions(hideEachMessage = spamHideEachMessage, checkContacts = spamCheckContacts, ads = spamAds)
}

/** SharedPreferences-backed settings, observable as one [StateFlow]. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    init {
        migrate()
    }

    private val state = MutableStateFlow(read())

    val settings: StateFlow<AppSettings> = state.asStateFlow()

    /** Snapshot for receivers and other non-UI callers. */
    val current: AppSettings get() = state.value

    fun update(transform: (AppSettings) -> AppSettings) {
        // The write is inside the lock too: two quick updates must reach the file in the order
        // they reached the state, or an older snapshot could be the one that stays on disk.
        synchronized(this) {
            val next = transform(state.value)
            state.value = next
            persist(next)
        }
    }

    /**
     * Brings an older settings file up to [VERSION] before it is read. Keep a stored key's name
     * and meaning stable; when one has to change, add its step here (`stored < 2` and so on)
     * and raise [VERSION]. Nothing has needed a step yet, so only the version is recorded and
     * every stored value stays as it was.
     */
    private fun migrate() {
        val stored = prefs.getInt(KEY_VERSION, 0)
        if (stored >= VERSION) return
        prefs.edit { putInt(KEY_VERSION, VERSION) }
    }

    private fun persist(next: AppSettings) {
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
            putString(KEY_SPAM_ADS, next.spamAds.name)
            putBoolean(KEY_APP_LOCK, next.appLock)
            putString(KEY_LOCK_AFTER, next.lockAfter.name)
            putString(KEY_NOTIFICATION_PREVIEW, next.notificationPreview.name)
            putString(KEY_LINK_PREVIEWS, next.linkPreviews.name)
            putString(KEY_SPAM_AUTO_DELETE, next.spamAutoDelete.name)
            putString(KEY_OLD_AUTO_DELETE, next.oldMessagesAutoDelete.name)
            putBoolean(KEY_SETUP_SEEN, next.setupSeen)
            putBoolean(KEY_SETUP_SPAM, next.setupSpamChosen)
            putBoolean(KEY_SETUP_CARD_DISMISSED, next.setupCardDismissed)
            putBoolean(KEY_AUTO_UPDATE_CHECK, next.autoUpdateCheck)
            putBoolean(KEY_BUSINESS_NAMES, next.businessNames)
            putBoolean(KEY_BANK_CARDS, next.bankCards)
            putString(KEY_BANK_MINIMUM, next.bankMinimum.name)
            putBoolean(KEY_MONEY, next.money)
            putString(KEY_MONEY_MINIMUM, next.moneyMinimum.name)
            putString(KEY_MONEY_DEPOSIT_MINIMUM, next.moneyDepositMinimum.name)
            putBoolean(KEY_MONEY_ASK_ON_CARD, next.moneyAskOnCard)
            putBoolean(KEY_MONEY_ASK_AT_UNLOCK, next.moneyAskAtUnlock)
            putInt(KEY_MONEY_MONTH_START, next.moneyMonthStart)
            putBoolean(KEY_MONEY_COUNT_PEOPLE, next.moneyCountPeople)
            putBoolean(KEY_MONEY_AUTO_SALES, next.moneyAutoSales)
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
            spamAds = enumOf(KEY_SPAM_ADS, defaults.spamAds),
            appLock = prefs.getBoolean(KEY_APP_LOCK, defaults.appLock),
            lockAfter = enumOf(KEY_LOCK_AFTER, defaults.lockAfter),
            notificationPreview = enumOf(KEY_NOTIFICATION_PREVIEW, defaults.notificationPreview),
            linkPreviews = enumOf(KEY_LINK_PREVIEWS, defaults.linkPreviews),
            spamAutoDelete = enumOf(KEY_SPAM_AUTO_DELETE, defaults.spamAutoDelete),
            oldMessagesAutoDelete = enumOf(KEY_OLD_AUTO_DELETE, defaults.oldMessagesAutoDelete),
            setupSeen = prefs.getBoolean(KEY_SETUP_SEEN, defaults.setupSeen),
            setupSpamChosen = prefs.getBoolean(KEY_SETUP_SPAM, defaults.setupSpamChosen),
            setupCardDismissed = prefs.getBoolean(KEY_SETUP_CARD_DISMISSED, defaults.setupCardDismissed),
            autoUpdateCheck = prefs.getBoolean(KEY_AUTO_UPDATE_CHECK, defaults.autoUpdateCheck),
            businessNames = prefs.getBoolean(KEY_BUSINESS_NAMES, defaults.businessNames),
            bankCards = prefs.getBoolean(KEY_BANK_CARDS, bankCardsByDefault()),
            bankMinimum = enumOf(KEY_BANK_MINIMUM, defaults.bankMinimum),
            money = prefs.getBoolean(KEY_MONEY, defaults.money),
            moneyMinimum = enumOf(KEY_MONEY_MINIMUM, defaults.moneyMinimum),
            moneyDepositMinimum = enumOf(KEY_MONEY_DEPOSIT_MINIMUM, defaults.moneyDepositMinimum),
            moneyAskOnCard = prefs.getBoolean(KEY_MONEY_ASK_ON_CARD, defaults.moneyAskOnCard),
            moneyAskAtUnlock = prefs.getBoolean(KEY_MONEY_ASK_AT_UNLOCK, defaults.moneyAskAtUnlock),
            moneyMonthStart = prefs.getInt(KEY_MONEY_MONTH_START, defaults.moneyMonthStart).coerceIn(1, 28),
            moneyCountPeople = prefs.getBoolean(KEY_MONEY_COUNT_PEOPLE, defaults.moneyCountPeople),
            moneyAutoSales = prefs.getBoolean(KEY_MONEY_AUTO_SALES, defaults.moneyAutoSales),
        )
    }

    /** On, except for someone who, before bank cards came, had turned popups off or message text hidden everywhere. */
    private fun bankCardsByDefault(): Boolean =
        prefs.getBoolean(KEY_OVERLAY, true) && prefs.getString(KEY_NOTIFICATION_PREVIEW, null) != NotificationPreview.Hide.name

    private inline fun <reified E : Enum<E>> enumOf(key: String, default: E): E {
        val name = prefs.getString(key, null) ?: return default
        return enumValues<E>().firstOrNull { it.name == name } ?: default
    }

    internal companion object {
        /** The layout of the settings file; see [migrate]. */
        const val VERSION = 1
        const val KEY_VERSION = "settings_version"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_TEXT_SIZE = "text_size"

        /** Written by older versions; never read, removed on the next save. */
        private const val LEGACY_DYNAMIC = "dynamic_color"
        private const val KEY_AUTO_COPY = "otp_auto_copy"
        private const val KEY_OVERLAY = "otp_overlay"
        private const val KEY_HIDE_LOCK = "otp_hide_lock_screen"
        private const val KEY_CLEAR_CLIPBOARD = "otp_clear_clipboard"
        private const val KEY_AUTO_DELETE = "otp_auto_delete"
        private const val KEY_HIDE_FROM_INBOX = "otp_hide_from_inbox"
        private const val KEY_DELIVERY_REPORTS = "delivery_reports"
        private const val KEY_AUTO_DOWNLOAD_MMS = "auto_download_mms"
        private const val KEY_PREFERRED_SUB = "preferred_subscription_id"
        private const val KEY_BACKUP_MEDIA = "backup_include_media"
        private const val KEY_NOTIFY_SPAM = "notify_spam"
        private const val KEY_SPAM_HIDE_EACH = "spam_hide_each_message"
        private const val KEY_SPAM_CHECK_CONTACTS = "spam_check_contacts"
        private const val KEY_SPAM_ADS = "spam_ads"
        private const val KEY_APP_LOCK = "app_lock"
        private const val KEY_LOCK_AFTER = "lock_after"
        private const val KEY_NOTIFICATION_PREVIEW = "notification_preview"
        private const val KEY_LINK_PREVIEWS = "link_previews"
        private const val KEY_SPAM_AUTO_DELETE = "spam_auto_delete"
        private const val KEY_OLD_AUTO_DELETE = "old_messages_auto_delete"
        private const val KEY_SETUP_SEEN = "setup_seen"
        private const val KEY_SETUP_SPAM = "setup_spam_chosen"
        private const val KEY_SETUP_CARD_DISMISSED = "setup_card_dismissed"
        private const val KEY_AUTO_UPDATE_CHECK = "auto_update_check"
        private const val KEY_BUSINESS_NAMES = "business_names"
        private const val KEY_BANK_CARDS = "bank_cards"
        private const val KEY_BANK_MINIMUM = "bank_minimum"
        private const val KEY_MONEY = "money"
        private const val KEY_MONEY_MINIMUM = "money_minimum"
        private const val KEY_MONEY_DEPOSIT_MINIMUM = "money_deposit_minimum"
        private const val KEY_MONEY_ASK_ON_CARD = "money_ask_on_card"
        private const val KEY_MONEY_ASK_AT_UNLOCK = "money_ask_at_unlock"
        private const val KEY_MONEY_MONTH_START = "money_month_start"
        private const val KEY_MONEY_COUNT_PEOPLE = "money_count_people"
        private const val KEY_MONEY_AUTO_SALES = "money_auto_sales"
    }
}
