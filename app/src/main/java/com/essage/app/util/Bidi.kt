package com.essage.app.util

import java.util.Locale

/** Keeps a number or a list of names in reading order inside right-to-left text ("+1 555…" stays "+1 555…"). */
internal fun ltr(text: String): String = "\u2066$text\u2069"

/**
 * Facts in one line, in the app's own direction: "PDF · ۱۸۰ کیلوبایت". The marks keep a Persian
 * number beside its own words; after a Latin word it would join that instead.
 */
internal fun factLine(vararg facts: String?, locale: Locale = Locale.getDefault()): String {
    val mark = if (locale.language == "fa") "\u200F" else ""
    return facts.filterNotNull().joinToString(" · ") { mark + it }
}
