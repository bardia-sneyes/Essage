package com.essage.app.util

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * Translated text for code that has no Compose or Context at hand (view models, the notifier,
 * receivers). Reads the app's resources, so it follows the app language. Composables use
 * stringResource instead.
 */
object AppText {
    @Volatile
    private var context: Context? = null

    fun install(context: Context) {
        this.context = context.applicationContext
    }

    /** [id] in the current language; empty before [install] (plain JVM tests). */
    fun get(@StringRes id: Int, vararg args: Any): String {
        val c = context ?: return ""
        return if (args.isEmpty()) c.getString(id) else c.getString(id, *args)
    }

    fun plural(@PluralsRes id: Int, count: Int, vararg args: Any): String {
        val c = context ?: return ""
        return c.resources.getQuantityString(id, count, *(if (args.isEmpty()) arrayOf<Any>(count) else args))
    }
}
