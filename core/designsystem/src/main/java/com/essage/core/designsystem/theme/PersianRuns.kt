package com.essage.core.designsystem.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDirection

/**
 * Where Persian (any Arabic-script) text sits in a string, so it can be set in Vazirmatn directly
 * rather than through the font fallback a phone may override (see [EssageFonts]).
 */
object PersianRuns {
    fun isArabicScript(c: Char): Boolean =
        c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\u08A0'..'\u08FF' ||
            c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'

    /** Kept inside a run between two Arabic-script letters: spaces, joiners and the ZWNJ. */
    private fun isGlue(c: Char): Boolean = c == ' ' || c == '‌' || c == '‍' || c == ' '

    /** Each Arabic-script stretch of [text], spaces between its words included; end exclusive. */
    fun find(text: CharSequence): List<IntRange> {
        var i = 0
        val runs = ArrayList<IntRange>()
        while (i < text.length) {
            if (!isArabicScript(text[i])) {
                i++
                continue
            }
            val start = i
            var end = i + 1
            var j = end
            while (j < text.length) {
                val c = text[j]
                when {
                    isArabicScript(c) -> end = ++j
                    isGlue(c) -> j++
                    else -> break
                }
            }
            runs += start until end
            i = j.coerceAtLeast(end)
        }
        return runs
    }

    fun has(text: CharSequence): Boolean = text.any(::isArabicScript)
}

/** [text] with its Persian runs in [persian]; the same string when there are none. */
fun AnnotatedString.withPersianFont(persian: FontFamily): AnnotatedString {
    if (!PersianRuns.has(text)) return this
    val builder = AnnotatedString.Builder(this)
    PersianRuns.find(text).forEach { builder.addStyle(SpanStyle(fontFamily = persian), it.first, it.last + 1) }
    return builder.toAnnotatedString()
}

/** [text] as an [AnnotatedString] with its Persian runs in Vazirmatn, for a plain [androidx.compose.material3.Text]. */
@Composable
fun rememberPersianText(text: String): AnnotatedString {
    val persian = EssageTheme.typography.fonts.persian
    return remember(text, persian) { AnnotatedString(text).withPersianFont(persian) }
}

/** For a text field: what is typed shows its Persian runs in Vazirmatn, offsets unchanged. */
class PersianFontTransformation(private val persian: FontFamily) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(text.withPersianFont(persian), OffsetMapping.Identity)

    override fun equals(other: Any?): Boolean = other is PersianFontTransformation && other.persian == persian

    override fun hashCode(): Int = persian.hashCode()
}

/**
 * One direction for all of [text], from its first letter. Android otherwise picks a direction per
 * line, so the date and time lines under a Persian bank text would sit on the left.
 */
fun directionOf(text: CharSequence): TextDirection {
    for (c in text) {
        when (Character.getDirectionality(c)) {
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return TextDirection.Ltr
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return TextDirection.Rtl
        }
    }
    return TextDirection.Content
}
