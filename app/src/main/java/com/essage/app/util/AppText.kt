package com.essage.app.util

import android.content.Context
import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Translated text for code that has no Compose or Context at hand (view models, the notifier,
 * receivers). Reads the app's resources, so it follows the app language. Composables use
 * stringResource instead.
 */
object AppText {
    @Volatile
    private var context: Context? = null

    /** Resources per explicitly asked language, for [getFor]. */
    private val localized = ConcurrentHashMap<Locale, Context>()

    fun install(context: Context) {
        this.context = context.applicationContext
        localized.clear()
    }

    /** [id] in the current language; empty before [install] (plain JVM tests). */
    fun get(@StringRes id: Int, vararg args: Any): String {
        val c = context ?: return ""
        return if (args.isEmpty()) c.getString(id) else c.getString(id, *args)
    }

    /** [id] in [locale] instead of the app language, so a label follows the locale it is formatted in. Empty before [install]. */
    fun getFor(locale: Locale, @StringRes id: Int): String {
        val c = context ?: return ""
        val inLocale = localized.getOrPut(locale) {
            c.createConfigurationContext(Configuration(c.resources.configuration).apply { setLocale(locale) })
        }
        return inLocale.getString(id)
    }

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String {
        val c = context ?: return ""
        return c.resources.getQuantityString(id, count, *(if (args.isEmpty()) arrayOf<Any>(count) else args))
    }

    /** Whether the phone is set to the 24-hour clock; true before [install] (plain JVM tests). */
    fun is24Hour(): Boolean {
        val c = context ?: return true
        return DateFormat.is24HourFormat(c)
    }
}
