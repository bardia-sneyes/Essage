package com.essage.app.settings

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList

/** Essage's own language, apart from the phone's (Android 13+, the system keeps it). */
enum class AppLanguage(val tag: String?) {
    System(null),
    English("en"),
    Persian("fa"),
    ;

    companion object {
        /** The phone lets apps pick their own language. */
        val supported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

        fun current(context: Context): AppLanguage {
            if (!supported) return System
            val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales ?: return System
            if (locales.isEmpty) return System
            val language = locales[0].language
            return entries.firstOrNull { it.tag == language } ?: System
        }

        /** Switches the app language; the system recreates the screens in it. */
        fun apply(context: Context, language: AppLanguage) {
            if (!supported) return
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            manager.applicationLocales = if (language.tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language.tag)
        }
    }
}
