package com.essage.app.settings

import android.content.Context
import androidx.core.content.edit
import com.essage.core.designsystem.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    /** Take the accent from the wallpaper (Android 12+). */
    val dynamicColor: Boolean = false,
    val otpAutoCopy: Boolean = false,
    val otpOverlay: Boolean = true,
    val otpHideOnLockScreen: Boolean = true,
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
)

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
            putBoolean(KEY_DYNAMIC, next.dynamicColor)
            putBoolean(KEY_AUTO_COPY, next.otpAutoCopy)
            putBoolean(KEY_OVERLAY, next.otpOverlay)
            putBoolean(KEY_HIDE_LOCK, next.otpHideOnLockScreen)
            putBoolean(KEY_DELIVERY_REPORTS, next.deliveryReports)
            putBoolean(KEY_AUTO_DOWNLOAD_MMS, next.autoDownloadMms)
            putInt(KEY_PREFERRED_SUB, next.preferredSubscriptionId)
            putBoolean(KEY_BACKUP_MEDIA, next.backupIncludeMedia)
            putBoolean(KEY_NOTIFY_SPAM, next.notifySpam)
        }
    }

    private fun read(): AppSettings {
        val defaults = AppSettings()
        val theme = prefs.getString(KEY_THEME, null)
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
            ?: defaults.themeMode
        return AppSettings(
            themeMode = theme,
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC, defaults.dynamicColor),
            otpAutoCopy = prefs.getBoolean(KEY_AUTO_COPY, defaults.otpAutoCopy),
            otpOverlay = prefs.getBoolean(KEY_OVERLAY, defaults.otpOverlay),
            otpHideOnLockScreen = prefs.getBoolean(KEY_HIDE_LOCK, defaults.otpHideOnLockScreen),
            deliveryReports = prefs.getBoolean(KEY_DELIVERY_REPORTS, defaults.deliveryReports),
            autoDownloadMms = prefs.getBoolean(KEY_AUTO_DOWNLOAD_MMS, defaults.autoDownloadMms),
            preferredSubscriptionId = prefs.getInt(KEY_PREFERRED_SUB, defaults.preferredSubscriptionId),
            backupIncludeMedia = prefs.getBoolean(KEY_BACKUP_MEDIA, defaults.backupIncludeMedia),
            notifySpam = prefs.getBoolean(KEY_NOTIFY_SPAM, defaults.notifySpam),
        )
    }

    private companion object {
        const val KEY_THEME = "theme_mode"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_AUTO_COPY = "otp_auto_copy"
        const val KEY_OVERLAY = "otp_overlay"
        const val KEY_HIDE_LOCK = "otp_hide_lock_screen"
        const val KEY_DELIVERY_REPORTS = "delivery_reports"
        const val KEY_AUTO_DOWNLOAD_MMS = "auto_download_mms"
        const val KEY_PREFERRED_SUB = "preferred_subscription_id"
        const val KEY_BACKUP_MEDIA = "backup_include_media"
        const val KEY_NOTIFY_SPAM = "notify_spam"
    }
}
