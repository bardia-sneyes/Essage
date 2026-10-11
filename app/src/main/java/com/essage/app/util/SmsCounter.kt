package com.essage.app.util

/** How many SMS parts a text needs, and how much room is left in the last one. */
data class SmsCount(val segments: Int, val remaining: Int, val unicode: Boolean)

object SmsCounter {
    // GSM 03.38 default alphabet; anything outside it (and the extension table) forces UCS-2.
    private const val GSM_BASIC =
        "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?" +
            "¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà"
    private const val GSM_EXTENSION = "^{}\\[~]|€\u000C"

    fun count(text: String): SmsCount {
        if (text.isEmpty()) return SmsCount(segments = 0, remaining = 160, unicode = false)
        var septets = 0
        var gsm = true
        for (c in text) {
            when {
                GSM_BASIC.indexOf(c) >= 0 -> septets += 1
                GSM_EXTENSION.indexOf(c) >= 0 -> septets += 2
                else -> {
                    gsm = false
                    break
                }
            }
        }
        val units = if (gsm) septets else text.length
        val single = if (gsm) 160 else 70
        val multi = if (gsm) 153 else 67
        if (units <= single) return SmsCount(1, single - units, unicode = !gsm)
        val segments = (units + multi - 1) / multi
        return SmsCount(segments, segments * multi - units, unicode = !gsm)
    }
}
