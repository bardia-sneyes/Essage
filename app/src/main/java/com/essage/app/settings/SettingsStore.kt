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
        )
    }

    private companion object {
        const val KEY_THEME = "theme_mode"
        const val KEY_DYNAMIC = "dynamic_color"
        const val KEY_AUTO_COPY = "otp_auto_copy"
        const val KEY_OVERLAY = "otp_overlay"
        const val KEY_HIDE_LOCK = "otp_hide_lock_screen"
    }
}
