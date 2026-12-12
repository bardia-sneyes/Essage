package com.essage.core.designsystem.theme

import java.util.Locale

/**
 * [number] as the app's language writes it: "1,204.5" is "۱٬۲۰۴٫۵" in Persian. For counts, sizes,
 * times and amounts. What is dialled, typed or copied (phone numbers, one-time codes) and what
 * people wrote themselves keeps its own digits.
 */
fun localDigits(number: String, locale: Locale = Locale.getDefault()): String {
    if (locale.language != "fa") return number
    return buildString(number.length) {
        number.forEach { c ->
            append(
                when (c) {
                    in '0'..'9' -> '۰' + (c - '0')
                    '.' -> '٫'
                    ',' -> '٬'
                    else -> c
                },
            )
        }
    }
}

/** A count in the digits of the app's language. */
fun localDigits(count: Int, locale: Locale = Locale.getDefault()): String = localDigits(count.toString(), locale)
